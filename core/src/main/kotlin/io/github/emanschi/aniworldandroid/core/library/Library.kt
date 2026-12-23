package io.github.emanschi.aniworldandroid.core.library

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import java.time.Instant

/** Gespeicherter Fortschritt einer Folge. */
data class EpisodeProgress(
    /** Sekunden. */
    val position: Double,
    /** Sekunden, 0 wenn unbekannt. */
    val duration: Double,
    /** Ab 90 % oder von Hand markiert. */
    val watched: Boolean,
    val updatedAt: Instant,
) {
    val fraction: Double get() = if (duration > 0) (position / duration).coerceIn(0.0, 1.0) else 0.0

    companion object {
        /** Ab hier gilt eine Folge als gesehen: 90 % oder weniger als eine Minute übrig. */
        fun isFinished(position: Double, duration: Double): Boolean =
            duration > 0 && (position / duration >= 0.9 || duration - position < 60)

        /** Letzter Teil, in dem der Player die nächste Folge anbietet: 10 %, bei langen höchstens 5 Minuten. */
        fun offersNext(position: Double, duration: Double): Boolean =
            duration > 0 && position < duration && position / duration >= 0.9 && duration - position <= 300
    }
}

/** Eine Zeile in „Weiterschauen“: die zuletzt geschaute Folge einer Serie (höchstens eine pro Serie). */
data class WatchEntry(
    val series: SeriesSummary,
    val episode: EpisodeRef,
    val language: StreamLanguage?,
    val position: Double,
    val duration: Double,
    val updatedAt: Instant,
    /** Die Folge ist zu Ende; ein Tipp spielt die nächste. */
    val isFinished: Boolean,
) {
    val id: String get() = series.slug
    val fraction: Double get() = if (duration > 0) (position / duration).coerceIn(0.0, 1.0) else 0.0
    val remaining: Double get() = maxOf(duration - position, 0.0)
}

/** Eine gemerkte Serie mit Zeitpunkt. */
data class FavoriteEntry(val series: SeriesSummary, val addedAt: Instant) {
    val id: String get() = series.slug
}

/** Eigene Intro-/Outro-Zeiten für eine Folge oder eine ganze Staffel; gehen der Datenbank vor. */
data class CustomSkip(
    val seriesSlug: String,
    val season: Int,
    /** null = gilt für die ganze Staffel. */
    val episode: Int?,
    val introStart: Double? = null,
    val introEnd: Double? = null,
    val outroStart: Double? = null,
    val outroEnd: Double? = null,
    val updatedAt: Instant,
) {
    val key: String get() = key(seriesSlug, season, episode)
    val hasIntro: Boolean get() = introStart != null && introEnd != null && introEnd > introStart
    val hasOutro: Boolean get() = outroStart != null && outroEnd != null && outroEnd > outroStart

    companion object {
        fun key(seriesSlug: String, season: Int, episode: Int?): String = "$seriesSlug|s$season|e${episode?.toString() ?: "all"}"
    }
}

/**
 * Wie weit „Intro überspringen“ bei einer Folge oder ganzen Serie springt, wenn die genauen Zeiten fehlen.
 * Der genauere Eintrag gewinnt: Folge, dann Serie, dann [STANDARD].
 */
data class IntroLength(
    val seriesSlug: String,
    /** Beide null = gilt für die ganze Serie. */
    val season: Int? = null,
    val episode: Int? = null,
    val seconds: Int,
    val updatedAt: Instant,
) {
    val key: String get() = key(seriesSlug, season, episode)

    companion object {
        val RANGE = 5..300
        const val STANDARD = 85

        fun key(seriesSlug: String, season: Int? = null, episode: Int? = null): String =
            if (season == null || episode == null) "$seriesSlug|series" else "$seriesSlug|s$season|e$episode"

        /** Ganze Sekunden zwischen zwei Stellen im Video, null wenn das kein Intro sein kann. */
        fun measured(from: Double, to: Double): Int? {
            val length = Math.round(to - from)
            return if (length in RANGE.first.toLong()..RANGE.last.toLong()) length.toInt() else null
        }
    }
}

/**
 * Lokale Bibliothek: Favoriten, „Weiterschauen“ und Fortschritt pro Folge (Logik von `LibraryStore` unter
 * iOS, ohne Speichern und Oberfläche). Nicht threadsicher; die App ruft sie nur vom Hauptthread auf.
 *
 * Die Grabsteine (`…Tombstones`, `historyClearedAt`, `resetAt`) braucht der spätere Abgleich mit
 * anderen Geräten; sie werden mitgespeichert, damit nichts Gelöschtes zurückkommt.
 */
class Library(private val clock: () -> Instant = Instant::now) {
    /** Gemerkte Serien, neueste zuerst. */
    var favorites: List<FavoriteEntry> = emptyList()
        internal set

    /** „Weiterschauen“, neueste zuerst, eine pro Serie. */
    var history: List<WatchEntry> = emptyList()
        internal set

    /** Fortschritt pro `EpisodeRef.id`. */
    var progressByEpisode: Map<String, EpisodeProgress> = emptyMap()
        internal set

    /** Zuletzt gewählte Sprache pro Serie. */
    var languageBySlug: Map<String, StreamLanguage> = emptyMap()
        internal set

    /** Eigene Intro/Outro-Zeiten nach [CustomSkip.key]. */
    var customSkips: Map<String, CustomSkip> = emptyMap()
        internal set

    /** Eigene Intro-Dauern nach [IntroLength.key]. */
    var introLengths: Map<String, IntroLength> = emptyMap()
        internal set

    /** Serien, bei denen der Hinweis „Kein Intro hinterlegt“ aus ist (nur lokal). */
    var mutedSkipPromptSlugs: Set<String> = emptySet()
        internal set

    internal var languageTimes: Map<String, Instant> = emptyMap()
    internal var favoriteTombstones: Map<String, Instant> = emptyMap()
    internal var historyTombstones: Map<String, Instant> = emptyMap()
    internal var historyClearedAt: Instant? = null
    internal var resetAt: Instant? = null
    internal var customSkipTombstones: Map<String, Instant> = emptyMap()
    internal var introLengthTombstones: Map<String, Instant> = emptyMap()

    // Favoriten

    fun isFavorite(slug: String): Boolean = favorites.any { it.series.slug == slug }

    fun toggleFavorite(series: SeriesSummary) {
        if (isFavorite(series.slug)) {
            removeFavorite(series.slug)
        } else {
            favorites = listOf(FavoriteEntry(series, clock())) + favorites
        }
    }

    fun removeFavorite(slug: String) {
        favorites = favorites.filterNot { it.series.slug == slug }
        favoriteTombstones = favoriteTombstones + (slug to clock())
    }

    /**
     * Übernimmt den aktuellen Cover-Link einer Serie in Favorit und Verlauf (alte Links laden seit dem
     * Redesign nicht mehr). Gibt zurück, ob sich etwas geändert hat.
     */
    fun refreshCover(series: SeriesSummary): Boolean {
        val cover = series.coverUrl ?: return false
        var changed = false
        favorites = favorites.map {
            if (it.series.slug == series.slug && it.series.coverUrl != cover) {
                changed = true
                it.copy(series = it.series.copy(coverUrl = cover))
            } else {
                it
            }
        }
        history = history.map {
            if (it.series.slug == series.slug && it.series.coverUrl != cover) {
                changed = true
                it.copy(series = it.series.copy(coverUrl = cover))
            } else {
                it
            }
        }
        return changed
    }

    // Fortschritt und Verlauf

    fun progress(episode: EpisodeRef): EpisodeProgress? = progressByEpisode[episode.id]

    /** Vom Player regelmäßig und beim Stoppen aufgerufen. */
    fun updateProgress(series: SeriesSummary, episode: EpisodeRef, language: StreamLanguage?, position: Double, duration: Double) {
        if (!position.isFinite() || position < 0) return
        val dur = if (duration.isFinite() && duration > 0) duration else 0.0
        val now = clock()
        val finished = EpisodeProgress.isFinished(position, dur)
        val old = progressByEpisode[episode.id] ?: EpisodeProgress(0.0, 0.0, false, now)
        val p = old.copy(
            position = position,
            duration = if (dur > 0) dur else old.duration,
            watched = old.watched || finished,
            updatedAt = now,
        )
        progressByEpisode = progressByEpisode + (episode.id to p)
        upsertHistory(WatchEntry(series, episode, language, position, p.duration, now, finished))
        if (language != null) {
            languageBySlug = languageBySlug + (series.slug to language)
            languageTimes = languageTimes + (series.slug to now)
        }
    }

    fun setWatched(watched: Boolean, episode: EpisodeRef, series: SeriesSummary) {
        val now = clock()
        val old = progressByEpisode[episode.id] ?: EpisodeProgress(0.0, 0.0, false, now)
        if (watched) {
            val p = old.copy(watched = true, updatedAt = now, position = if (old.duration > 0) old.duration else old.position)
            progressByEpisode = progressByEpisode + (episode.id to p)
            if (!hasLaterHistoryEntry(episode)) {
                upsertHistory(WatchEntry(series, episode, languageBySlug[series.slug], p.position, p.duration, now, true))
            }
        } else {
            progressByEpisode = progressByEpisode + (episode.id to old.copy(watched = false, position = 0.0, updatedAt = now))
            val entry = history.firstOrNull { it.series.slug == series.slug }
            if (entry != null && entry.episode.id == episode.id) {
                history = history.filterNot { it.series.slug == series.slug }
                historyTombstones = historyTombstones + (series.slug to now)
            }
        }
    }

    /** Markiert alle Folgen der Staffel bis einschließlich `episode` als gesehen. */
    fun markWatchedUpTo(episode: EpisodeRef, episodes: List<EpisodeRef>, series: SeriesSummary) {
        val targets = episodes.filter { it.season == episode.season && it.number <= episode.number && !it.isUpcoming }.toMutableList()
        if (targets.none { it.id == episode.id }) targets += episode
        markAll(targets)
        if (!hasLaterHistoryEntry(episode)) {
            val p = progressByEpisode[episode.id]
            upsertHistory(
                WatchEntry(series, episode, languageBySlug[series.slug], p?.position ?: 0.0, p?.duration ?: 0.0, clock(), true),
            )
        }
    }

    /** Markiert die Folgen als gesehen; „Weiterschauen“ zeigt dann auf die letzte davon. */
    fun markWatched(all: List<EpisodeRef>, series: SeriesSummary) {
        // Angekündigte Folgen kann noch niemand gesehen haben.
        val episodes = all.filterNot { it.isUpcoming }
        if (episodes.isEmpty()) return
        markAll(episodes)
        val last = episodes.maxWith(compareBy<EpisodeRef> { it.season }.thenBy { it.number })
        if (!hasLaterHistoryEntry(last)) {
            val p = progressByEpisode[last.id]
            upsertHistory(WatchEntry(series, last, languageBySlug[series.slug], p?.position ?: 0.0, p?.duration ?: 0.0, clock(), true))
        }
    }

    private fun markAll(episodes: List<EpisodeRef>) {
        val now = clock()
        val updated = progressByEpisode.toMutableMap()
        for (ep in episodes) {
            val old = updated[ep.id] ?: EpisodeProgress(0.0, 0.0, false, now)
            updated[ep.id] = old.copy(watched = true, position = if (old.duration > 0) old.duration else old.position, updatedAt = now)
        }
        progressByEpisode = updated
    }

    fun allWatched(episodes: List<EpisodeRef>): Boolean =
        episodes.isNotEmpty() && episodes.all { progressByEpisode[it.id]?.watched == true }

    /** Ob eine Folge der Serie (oder einer Staffel) Fortschritt hat oder gesehen ist. */
    fun hasProgress(seriesSlug: String, season: Int? = null): Boolean =
        progressByEpisode.any { (id, p) -> matches(id, seriesSlug, season) && (p.watched || p.position > 0) }

    /**
     * Setzt Position und „gesehen“ einer Folge, Staffel oder Serie zurück. Einträge bleiben mit neuem Datum
     * erhalten (nicht gelöscht), damit ein Abgleich den alten Stand nicht zurückholt. Der Verlauf geht mit.
     */
    fun resetProgress(seriesSlug: String, season: Int? = null, episodeId: String? = null): Boolean {
        val now = clock()
        var changed = false
        val updated = progressByEpisode.toMutableMap()
        for ((id, p) in progressByEpisode) {
            if (episodeId != null && id != episodeId) continue
            if (!matches(id, seriesSlug, season) || !(p.watched || p.position > 0)) continue
            updated[id] = p.copy(position = 0.0, watched = false, updatedAt = now)
            changed = true
        }
        progressByEpisode = updated
        val entry = history.firstOrNull { it.series.slug == seriesSlug }
        if (entry != null && (episodeId?.let { it == entry.episode.id } ?: matches(entry.episode.id, seriesSlug, season))) {
            history = history.filterNot { it.series.slug == seriesSlug }
            historyTombstones = historyTombstones + (seriesSlug to now)
            changed = true
        }
        return changed
    }

    fun removeFromHistory(slug: String) {
        history = history.filterNot { it.series.slug == slug }
        historyTombstones = historyTombstones + (slug to clock())
    }

    /** Leert nur „Weiterschauen“; der Fortschritt pro Folge bleibt. */
    fun clearHistory() {
        history = emptyList()
        historyClearedAt = clock()
        historyTombstones = emptyMap()
    }

    fun lastWatched(seriesSlug: String): WatchEntry? = history.firstOrNull { it.series.slug == seriesSlug }

    fun preferredLanguage(seriesSlug: String): StreamLanguage? = languageBySlug[seriesSlug]

    fun setPreferredLanguage(language: StreamLanguage, seriesSlug: String) {
        languageBySlug = languageBySlug + (seriesSlug to language)
        languageTimes = languageTimes + (seriesSlug to clock())
    }

    // Eigene Sprungzeiten

    /** Eintrag für eine Folge: erst der eigene der Folge, dann der der Staffel. */
    fun customSkip(seriesSlug: String, season: Int, episode: Int): CustomSkip? =
        listOf(episode, null).mapNotNull { customSkips[CustomSkip.key(seriesSlug, season, it)] }.firstOrNull { it.hasIntro }

    val customSkipList: List<CustomSkip>
        get() = customSkips.values.filter { it.hasIntro }.sortedWith(
            compareBy<CustomSkip> { it.seriesSlug }.thenBy { it.season }.thenBy { it.episode ?: -1 },
        )

    fun setCustomSkip(skip: CustomSkip) {
        // Outro-Zeiten werden nicht mehr angezeigt, sollen für ältere Versionen aber nicht verloren gehen.
        val old = customSkips[skip.key]
        val kept = if (!skip.hasOutro && old != null && old.hasOutro) skip.copy(outroStart = old.outroStart, outroEnd = old.outroEnd) else skip
        val stamped = kept.copy(updatedAt = clock())
        customSkips = customSkips + (stamped.key to stamped)
        customSkipTombstones = customSkipTombstones - stamped.key
    }

    fun removeCustomSkip(key: String) {
        if (key !in customSkips) return
        customSkips = customSkips - key
        customSkipTombstones = customSkipTombstones + (key to clock())
    }

    /** Eigene Intro-Dauer: erst die der Folge, dann die der Serie. */
    fun introLength(seriesSlug: String, season: Int, episode: Int): IntroLength? =
        introLengths[IntroLength.key(seriesSlug, season, episode)] ?: introLengths[IntroLength.key(seriesSlug)]

    val introLengthList: List<IntroLength> get() = introLengths.values.sortedBy { it.key }

    fun setIntroLength(item: IntroLength) {
        val stamped = item.copy(seconds = item.seconds.coerceIn(IntroLength.RANGE), updatedAt = clock())
        introLengths = introLengths + (stamped.key to stamped)
        introLengthTombstones = introLengthTombstones - stamped.key
    }

    fun removeIntroLength(key: String) {
        if (key !in introLengths) return
        introLengths = introLengths - key
        introLengthTombstones = introLengthTombstones + (key to clock())
    }

    fun isSkipPromptMuted(seriesSlug: String): Boolean = seriesSlug in mutedSkipPromptSlugs

    fun muteSkipPrompt(seriesSlug: String) {
        mutedSkipPromptSlugs = mutedSkipPromptSlugs + seriesSlug
    }

    fun resetMutedSkipPrompts() {
        mutedSkipPromptSlugs = emptySet()
    }

    /** Bester bekannter Titel einer Serie (Favoriten, dann Verlauf). */
    fun knownTitle(slug: String): String? =
        favorites.firstOrNull { it.series.slug == slug }?.series?.title ?: history.firstOrNull { it.series.slug == slug }?.series?.title

    /** Löscht Favoriten, Verlauf, Fortschritt und eigene Sprungzeiten. */
    fun resetAll() {
        favorites = emptyList()
        history = emptyList()
        progressByEpisode = emptyMap()
        languageBySlug = emptyMap()
        languageTimes = emptyMap()
        favoriteTombstones = emptyMap()
        historyTombstones = emptyMap()
        historyClearedAt = null
        customSkips = emptyMap()
        customSkipTombstones = emptyMap()
        introLengths = emptyMap()
        introLengthTombstones = emptyMap()
        mutedSkipPromptSlugs = emptySet()
        resetAt = clock()
    }

    private fun upsertHistory(entry: WatchEntry) {
        history = (listOf(entry) + history.filterNot { it.series.slug == entry.series.slug }).take(HISTORY_LIMIT)
    }

    /** Ob der Verlaufseintrag der Serie schon auf eine spätere Folge zeigt. */
    private fun hasLaterHistoryEntry(episode: EpisodeRef): Boolean {
        val e = history.firstOrNull { it.series.slug == episode.seriesSlug }?.episode ?: return false
        if (e.season == episode.season) return e.number > episode.number
        if (e.season == 0 || episode.season == 0) return false
        return e.season > episode.season
    }

    companion object {
        const val HISTORY_LIMIT = 50

        /** `EpisodeRef.id` ist „<slug>-s<staffel>e<nummer>“; genau prüfen, damit „naruto“ nicht „naruto-shippuden“ trifft. */
        internal fun matches(id: String, seriesSlug: String, season: Int?): Boolean {
            val prefix = "$seriesSlug-s"
            if (!id.startsWith(prefix)) return false
            val rest = id.substring(prefix.length)
            val e = rest.indexOf('e')
            if (e < 0) return false
            val s = rest.substring(0, e).toIntOrNull() ?: return false
            rest.substring(e + 1).toIntOrNull() ?: return false
            return season == null || season == s
        }
    }
}
