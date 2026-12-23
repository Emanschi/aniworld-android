package io.github.emanschi.aniworldandroid.core.library

import io.github.emanschi.aniworldandroid.core.json.ModelJson
import io.github.emanschi.aniworldandroid.core.json.ModelJson.bool
import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.double
import io.github.emanschi.aniworldandroid.core.json.ModelJson.int
import io.github.emanschi.aniworldandroid.core.json.ModelJson.obj
import io.github.emanschi.aniworldandroid.core.json.ModelJson.objects
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import io.github.emanschi.aniworldandroid.core.json.ModelJson.str
import io.github.emanschi.aniworldandroid.core.json.ModelJson.strings
import io.github.emanschi.aniworldandroid.core.stats.StatsJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * `library.json` im selben Format wie die iOS-App (`LibraryStore.Snapshot`). Kaputte Einträge werden beim
 * Lesen übersprungen; fehlende Schlüssel älterer Versionen bekommen ihren Standardwert.
 */
object LibraryJson {
    fun encode(lib: Library): String = buildJsonObject {
        put("favorites", JsonArray(lib.favorites.map(::encodeFavorite)))
        put("history", JsonArray(lib.history.map(::encodeWatch)))
        put("progress", JsonObject(lib.progressByEpisode.mapValues { encodeProgress(it.value) }))
        put("languages", JsonObject(lib.languageBySlug.mapValues { JsonPrimitive(it.value.key) }))
        put("languageTimes", dates(lib.languageTimes))
        put("favoriteTombstones", dates(lib.favoriteTombstones))
        put("historyTombstones", dates(lib.historyTombstones))
        lib.historyClearedAt?.let { putDate("historyClearedAt", it) }
        lib.resetAt?.let { putDate("resetAt", it) }
        put("customSkips", JsonArray(lib.customSkips.values.sortedBy { it.key }.map(::encodeSkip)))
        put("customSkipTombstones", dates(lib.customSkipTombstones))
        put("introLengths", JsonArray(lib.introLengthList.map(::encodeIntroLength)))
        put("introLengthTombstones", dates(lib.introLengthTombstones))
        put("mutedSkipPromptSlugs", ModelJson.strings(lib.mutedSkipPromptSlugs.sorted()))
    }.toString()

    /** Liest den Stand in eine neue [Library]; null, wenn der Text kein JSON-Objekt ist. */
    fun decode(json: String, clock: () -> Instant = Instant::now): Library? {
        val o = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
        return Library(clock).apply {
            favorites = o.objects("favorites").mapNotNull(::decodeFavorite)
            history = o.objects("history").mapNotNull(::decodeWatch)
            progressByEpisode = o.obj("progress").orEmpty().mapNotNull { (id, v) -> (v as? JsonObject)?.let(::decodeProgress)?.let { id to it } }.toMap()
            languageBySlug = o.obj("languages").orEmpty()
                .mapNotNull { (slug, v) -> ModelJson.language((v as? JsonPrimitive)?.content)?.let { slug to it } }.toMap()
            languageTimes = readDates(o.obj("languageTimes"))
            favoriteTombstones = readDates(o.obj("favoriteTombstones"))
            historyTombstones = readDates(o.obj("historyTombstones"))
            historyClearedAt = o.date("historyClearedAt")
            resetAt = o.date("resetAt")
            customSkips = o.objects("customSkips").mapNotNull(::decodeSkip).associateBy { it.key }
            customSkipTombstones = readDates(o.obj("customSkipTombstones"))
            introLengths = o.objects("introLengths").mapNotNull(::decodeIntroLength).associateBy { it.key }
            introLengthTombstones = readDates(o.obj("introLengthTombstones"))
            mutedSkipPromptSlugs = o.strings("mutedSkipPromptSlugs").toSet()
        }
    }

    /** Anzahl der gelesenen Einträge pro Schlüssel; weniger als in der Datei heißt, dass welche kaputt waren. */
    fun entryCounts(lib: Library): Map<String, Int> = mapOf(
        "favorites" to lib.favorites.size,
        "history" to lib.history.size,
        "progress" to lib.progressByEpisode.size,
        "languages" to lib.languageBySlug.size,
        "customSkips" to lib.customSkips.size,
        "introLengths" to lib.introLengths.size,
    )

    fun encodeFavorite(f: FavoriteEntry): JsonObject = buildJsonObject {
        put("series", ModelJson.encode(f.series))
        putDate("addedAt", f.addedAt)
    }

    fun decodeFavorite(o: JsonObject): FavoriteEntry? {
        val series = o.obj("series")?.let(ModelJson::decodeSummary) ?: return null
        return FavoriteEntry(series, o.date("addedAt") ?: Instant.EPOCH)
    }

    fun encodeWatch(w: WatchEntry): JsonObject = buildJsonObject {
        put("series", ModelJson.encode(w.series))
        put("episode", ModelJson.encode(w.episode))
        w.language?.let { put("language", it.key) }
        put("position", w.position)
        put("duration", w.duration)
        putDate("updatedAt", w.updatedAt)
        put("isFinished", w.isFinished)
    }

    fun decodeWatch(o: JsonObject): WatchEntry? {
        val series = o.obj("series")?.let(ModelJson::decodeSummary) ?: return null
        val episode = o.obj("episode")?.let(ModelJson::decodeEpisode) ?: return null
        return WatchEntry(
            series, episode, ModelJson.language(o.str("language")),
            o.double("position") ?: 0.0, o.double("duration") ?: 0.0,
            o.date("updatedAt") ?: Instant.EPOCH, o.bool("isFinished") ?: false,
        )
    }

    fun encodeProgress(p: EpisodeProgress): JsonObject = buildJsonObject {
        put("position", p.position)
        put("duration", p.duration)
        put("watched", p.watched)
        putDate("updatedAt", p.updatedAt)
    }

    fun decodeProgress(o: JsonObject): EpisodeProgress =
        EpisodeProgress(o.double("position") ?: 0.0, o.double("duration") ?: 0.0, o.bool("watched") ?: false, o.date("updatedAt") ?: Instant.EPOCH)

    fun encodeSkip(s: CustomSkip): JsonObject = buildJsonObject {
        put("seriesSlug", s.seriesSlug)
        put("season", s.season)
        s.episode?.let { put("episode", it) }
        s.introStart?.let { put("introStart", it) }
        s.introEnd?.let { put("introEnd", it) }
        s.outroStart?.let { put("outroStart", it) }
        s.outroEnd?.let { put("outroEnd", it) }
        putDate("updatedAt", s.updatedAt)
    }

    fun decodeSkip(o: JsonObject): CustomSkip? {
        val slug = o.str("seriesSlug") ?: return null
        val season = o.int("season") ?: return null
        return CustomSkip(
            slug, season, o.int("episode"),
            o.double("introStart"), o.double("introEnd"), o.double("outroStart"), o.double("outroEnd"),
            o.date("updatedAt") ?: Instant.EPOCH,
        )
    }

    fun encodeIntroLength(l: IntroLength): JsonObject = buildJsonObject {
        put("seriesSlug", l.seriesSlug)
        l.season?.let { put("season", it) }
        l.episode?.let { put("episode", it) }
        put("seconds", l.seconds)
        putDate("updatedAt", l.updatedAt)
    }

    fun decodeIntroLength(o: JsonObject): IntroLength? {
        val slug = o.str("seriesSlug") ?: return null
        val seconds = o.int("seconds") ?: return null
        return IntroLength(slug, o.int("season"), o.int("episode"), seconds, o.date("updatedAt") ?: return null)
    }

    private fun dates(map: Map<String, Instant>): JsonObject = JsonObject(map.mapValues { JsonPrimitive(StatsJson.encodeDate(it.value)) })

    private fun readDates(o: JsonObject?): Map<String, Instant> =
        o.orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toDoubleOrNull()?.let { k to StatsJson.decodeDate(it) } }.toMap()
}
