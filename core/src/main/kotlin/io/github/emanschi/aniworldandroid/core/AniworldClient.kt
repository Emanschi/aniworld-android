package io.github.emanschi.aniworldandroid.core

import io.github.emanschi.aniworldandroid.core.extract.ExtractorRegistry
import io.github.emanschi.aniworldandroid.core.http.HttpClient
import io.github.emanschi.aniworldandroid.core.http.HttpRequest
import io.github.emanschi.aniworldandroid.core.http.RequestThrottle
import io.github.emanschi.aniworldandroid.core.parse.CalendarParser
import io.github.emanschi.aniworldandroid.core.parse.EpisodeParser
import io.github.emanschi.aniworldandroid.core.parse.GenreParser
import io.github.emanschi.aniworldandroid.core.parse.HomeParser
import io.github.emanschi.aniworldandroid.core.parse.SearchParser
import io.github.emanschi.aniworldandroid.core.parse.SeriesParser
import io.github.emanschi.aniworldandroid.core.parse.Support
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.text.Collator
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Echte Umsetzung von [AniworldService] gegen aniworld.to (Gegenstück zu `AniworldClient.swift`).
 *
 * @param genreCacheDirectory Ordner für den Genre-Zwischenspeicher auf der Platte (z. B. `cacheDir/genres`
 *   der App); null schaltet ihn ab.
 * @param clock Millisekunden-Uhr für die Lebensdauer der Zwischenspeicher (Tests setzen eine eigene ein).
 */
class AniworldClient(
    val baseUrl: String = Aniworld.BASE_URL,
    private val http: HttpClient = HttpClient(),
    extractors: ExtractorRegistry = ExtractorRegistry.Default,
    private val genreCacheDirectory: File? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) : AniworldService {

    // Genre-Listen bestehen aus vielen kleinen Seiten; ein kürzerer Abstand mit ein paar gleichzeitigen
    // Anfragen hält ein großes Genre bei wenigen Sekunden. 429/5xx warten weiterhin über den HttpClient.
    private val pagingHttp = http.withThrottle(RequestThrottle(gap = 150.milliseconds))
    private val resolver = StreamResolver(http, extractors)
    private val genreCache = KeyedCache<List<SeriesSummary>>(GENRE_MEMORY_LIFETIME_MILLIS, clock)

    private fun url(path: String): String = checkNotNull(Support.absoluteUrl(path, baseUrl))

    override suspend fun search(query: String): List<SeriesSummary> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val request = HttpRequest(
            url("/api/search/suggest?term=${percentEncode(trimmed)}"),
            headers = mapOf("Accept" to "application/json", "X-Requested-With" to "XMLHttpRequest"),
        )
        val response = http.send(request)
        if (response.status >= 400) throw AniworldException.Http(response.status, response.url)
        return SearchParser.parse(response.text, trimmed, baseUrl)
    }

    override suspend fun seriesDetail(slug: String): SeriesDetail =
        SeriesParser.parseDetail(http.getText(url("/anime/$slug")), slug, baseUrl)

    override suspend fun episodes(slug: String, season: Int): List<EpisodeRef> =
        SeriesParser.parseEpisodes(http.getText(url(SeriesParser.seasonPath(slug, season))), slug, season, baseUrl)

    override suspend fun hosters(episode: EpisodeRef): List<HosterLink> =
        EpisodeParser.parseHosters(http.getText(canonicalUrl(episode, baseUrl)), baseUrl)

    override fun availableLanguages(hosters: List<HosterLink>, preferences: StreamPreferences): List<StreamLanguage> =
        StreamResolver.availableLanguages(hosters, preferences)

    override suspend fun resolveStream(
        hosters: List<HosterLink>,
        language: StreamLanguage?,
        preferences: StreamPreferences,
        verify: Boolean,
        excluding: Set<String>,
    ): ResolvedStream = resolver.resolve(hosters, language, preferences, verify, excluding)

    override suspend fun resolveVerifiedRedirect(
        url: String,
        hoster: String,
        language: StreamLanguage?,
        verify: Boolean,
    ): ResolvedStream = resolver.resolveVerified(url, hoster, language, verify)

    override suspend fun homeSections(): List<HomeSection> = HomeParser.parse(http.getText(baseUrl), baseUrl)

    override suspend fun genres(): List<GenreRef> {
        val list = GenreParser.parseGenres(http.getText(url("/suche")))
        if (list.isNotEmpty()) return list
        return GenreParser.parseGenres(http.getText(baseUrl))
    }

    /**
     * Alle Serien eines Genres; blättert durch `/genre/<slug>?page=<n>` (ein paar Seiten gleichzeitig).
     * Zwischengespeichert im Speicher (30 min) und auf der Platte (24 h), damit das Kombinieren von Genres
     * oder ein Neustart der App sofort geht. (`/animes` taugt dafür nicht: dort steht jede Serie nur unter
     * ihrem Hauptgenre.)
     */
    override suspend fun seriesInGenre(slug: String): List<SeriesSummary> = seriesInGenre(slug) { }

    override suspend fun seriesInGenre(
        slug: String,
        progress: suspend (List<SeriesSummary>) -> Unit,
    ): List<SeriesSummary> {
        val key = slug.trim('/', ' ', '\n', '\t').lowercase()
        if (key.isEmpty() || '/' in key) return emptyList()
        val result = genreCache.value(key) {
            readGenreFromDisk(key) ?: pagedGenre(key, progress).also { writeGenreToDisk(key, it) }
        }
        progress(result)
        return result
    }

    private suspend fun pagedGenre(slug: String, progress: suspend (List<SeriesSummary>) -> Unit): List<SeriesSummary> {
        val firstHtml = pagingHttp.getText(url("/genre/$slug"))
        val pages = mutableMapOf(1 to GenreParser.parseGenrePage(firstHtml, baseUrl))
        progress(merge(pages))
        val last = minOf(GenreParser.lastPage(firstHtml, slug), MAX_GENRE_PAGES)
        if (last < 2) return merge(pages)

        val lock = Mutex()
        val inFlight = Semaphore(GENRE_PAGES_IN_FLIGHT)
        coroutineScope {
            for (page in 2..last) {
                launch {
                    val items = inFlight.withPermit { genrePage(slug, page) }
                    lock.withLock {
                        pages[page] = items
                        progress(merge(pages))
                    }
                }
            }
        }
        return merge(pages)
    }

    private suspend fun genrePage(slug: String, page: Int): List<SeriesSummary> =
        GenreParser.parseGenrePage(pagingHttp.getText(url("/genre/$slug?page=$page")), baseUrl)

    private fun genreFile(slug: String): File? = genreCacheDirectory?.let { File(it, "$slug.json") }

    private fun readGenreFromDisk(slug: String): List<SeriesSummary>? {
        val file = genreFile(slug)?.takeIf { it.isFile } ?: return null
        if (clock() - file.lastModified() >= GENRE_DISK_LIFETIME_MILLIS) return null
        return runCatching { decodeSummaries(file.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun writeGenreToDisk(slug: String, list: List<SeriesSummary>) {
        if (list.isEmpty()) return
        val dir = genreCacheDirectory ?: return
        val file = genreFile(slug) ?: return
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$slug.json.tmp")
            tmp.writeText(encodeSummaries(list))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
            file.setLastModified(clock())
        }
    }

    override suspend fun allSeries(): List<SeriesSummary> {
        val list = GenreParser.parseSeriesList(http.getText(url("/animes")), baseUrl)
        val collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.SECONDARY }
        return list.sortedWith { a, b -> collator.compare(a.title, b.title) }
    }

    override suspend fun releaseCalendar(): List<CalendarDay> {
        val response = http.get(url("/api/calendar"), mapOf("Accept" to "application/json"))
        if (response.status >= 400) throw AniworldException.Http(response.status, response.url)
        return CalendarParser.parseJson(response.text, baseUrl)
    }

    /** Keine eingebauten Überspring-Zeiten: Intro/Outro legt der Nutzer fest, die App speichert sie. */
    override suspend fun skipTimes(seriesTitle: String, seriesSlug: String, season: Int, episode: Int): List<SkipTime> =
        emptyList()

    companion object {
        const val GENRE_MEMORY_LIFETIME_MILLIS = 30 * 60 * 1000L
        const val GENRE_DISK_LIFETIME_MILLIS = 24 * 60 * 60 * 1000L
        const val GENRE_PAGES_IN_FLIGHT = 4
        const val MAX_GENRE_PAGES = 50

        /** Schreibt alte Folgen-Adressen (`/anime/stream/...`, `/filme/film-<n>`) auf den heutigen Pfad um. */
        fun canonicalUrl(episode: EpisodeRef, baseUrl: String = Aniworld.BASE_URL): String =
            Support.normalizeLegacyUrl(episode.url, baseUrl)

        /** Seiten in Seitenreihenfolge, ohne doppelte Slugs. */
        fun merge(pages: Map<Int, List<SeriesSummary>>): List<SeriesSummary> {
            val seen = mutableSetOf<String>()
            return pages.keys.sorted().flatMap { pages[it].orEmpty() }.filter { seen.add(it.slug) }
        }

        /** Nur ASCII-Buchstaben, Ziffern und `-._~` bleiben; alles andere (auch Umlaute) wird als UTF-8 kodiert. */
        fun percentEncode(text: String): String = buildString {
            for (byte in text.encodeToByteArray()) {
                val c = (byte.toInt() and 0xFF).toChar()
                if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-._~") {
                    append(c)
                } else {
                    append('%').append(String.format(Locale.ROOT, "%02X", byte.toInt() and 0xFF))
                }
            }
        }

        /** JSON mit denselben Schlüsseln wie die iOS-App (`coverURL`); alte Cover-Links werden beim Lesen verworfen. */
        internal fun encodeSummaries(list: List<SeriesSummary>): String = buildJsonArray {
            for (s in list) {
                add(
                    buildJsonObject {
                        put("slug", s.slug)
                        put("title", s.title)
                        put("url", s.url)
                        put("description", s.description)
                        if (s.coverUrl != null) put("coverURL", s.coverUrl)
                    },
                )
            }
        }.toString()

        internal fun decodeSummaries(json: String): List<SeriesSummary> =
            (Json.parseToJsonElement(json) as JsonArray).mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                fun str(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val slug = str("slug") ?: return@mapNotNull null
                val url = str("url") ?: return@mapNotNull null
                SeriesSummary(slug, str("title") ?: slug, url, str("description").orEmpty(), str("coverURL"))
                    .withoutLegacyCover()
            }
    }
}

/**
 * Hält teure Werte pro Schlüssel eine Weile vor; gleichzeitige Aufrufe für denselben Schlüssel teilen sich
 * ein Laden. Schlägt das Laden fehl, bekommen alle Wartenden den Fehler und der nächste Aufruf lädt neu.
 */
internal class KeyedCache<V>(private val lifetimeMillis: Long, private val clock: () -> Long) {
    private val mutex = Mutex()
    private val stored = mutableMapOf<String, Pair<V, Long>>()
    private val loading = mutableMapOf<String, CompletableDeferred<V>>()

    suspend fun value(key: String, load: suspend () -> V): V {
        val (deferred, isLoader) = mutex.withLock {
            stored[key]?.let { (value, at) -> if (clock() - at < lifetimeMillis) return value }
            loading[key]?.let { return@withLock it to false }
            CompletableDeferred<V>().also { loading[key] = it } to true
        }
        if (!isLoader) return deferred.await()
        try {
            val value = load()
            mutex.withLock {
                stored[key] = value to clock()
                loading.remove(key)
            }
            deferred.complete(value)
            return value
        } catch (e: Throwable) {
            mutex.withLock { loading.remove(key) }
            deferred.completeExceptionally(if (e is CancellationException) AniworldException.Cancelled() else e)
            throw e
        }
    }
}
