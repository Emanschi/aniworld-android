package io.github.emanschi.aniworldandroid.core.json

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.GenreRef
import io.github.emanschi.aniworldandroid.core.SeasonRef
import io.github.emanschi.aniworldandroid.core.SeriesDetail
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.stats.StatsJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * JSON der Modelle mit denselben Schlüsseln wie die iOS-App (Swift `Codable`), damit gespeicherte Daten
 * und ein gemeinsamer Sync-Ordner zwischen beiden Apps lesbar bleiben. Das Lesen ist tolerant: Felder,
 * die ältere Versionen noch nicht kannten, bekommen ihren Standardwert; alte Cover-Links fallen weg.
 */
object ModelJson {
    // Hilfen für alle JSON-Formate der App

    fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }

    fun JsonObject.int(key: String): Int? = number(key)?.intOrNull

    fun JsonObject.double(key: String): Double? = number(key)?.doubleOrNull

    fun JsonObject.bool(key: String): Boolean? = number(key)?.booleanOrNull

    /** Zeitpunkt wie beim Standard-`JSONEncoder` von Swift (Sekunden seit 2001). */
    fun JsonObject.date(key: String): Instant? = double(key)?.let(StatsJson::decodeDate)

    fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

    fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty()

    fun JsonObjectBuilder.putDate(key: String, instant: Instant) {
        put(key, StatsJson.encodeDate(instant))
    }

    fun JsonObjectBuilder.putIfNotNull(key: String, value: String?) {
        if (value != null) put(key, value)
    }

    fun language(raw: String?): StreamLanguage? = raw?.let(StreamLanguage::fromKey)

    fun strings(list: List<String>): JsonArray = JsonArray(list.map(::JsonPrimitive))

    // Modelle

    fun encode(s: SeriesSummary): JsonObject = buildJsonObject {
        put("slug", s.slug)
        put("title", s.title)
        put("url", s.url)
        put("description", s.description)
        putIfNotNull("coverURL", s.coverUrl)
    }

    fun decodeSummary(o: JsonObject): SeriesSummary? {
        val slug = o.str("slug") ?: return null
        val url = o.str("url") ?: return null
        return SeriesSummary(slug, o.str("title") ?: slug, url, o.str("description").orEmpty(), o.str("coverURL"))
            .withoutLegacyCover()
    }

    fun encode(e: EpisodeRef): JsonObject = buildJsonObject {
        put("seriesSlug", e.seriesSlug)
        put("season", e.season)
        put("number", e.number)
        put("title", e.title)
        put("url", e.url)
        put("isUpcoming", e.isUpcoming)
        putIfNotNull("releaseNote", e.releaseNote)
    }

    /** Ältere Daten ohne `isUpcoming`/`releaseNote` gelten als erschienene Folge. */
    fun decodeEpisode(o: JsonObject): EpisodeRef? {
        val slug = o.str("seriesSlug") ?: return null
        val season = o.int("season") ?: return null
        val number = o.int("number") ?: return null
        val url = o.str("url") ?: return null
        return EpisodeRef(slug, season, number, o.str("title").orEmpty(), url, o.bool("isUpcoming") ?: false, o.str("releaseNote"))
    }

    fun encode(d: SeriesDetail): JsonObject = buildJsonObject {
        put("summary", encode(d.summary))
        put("description", d.description)
        putIfNotNull("coverURL", d.coverUrl)
        putIfNotNull("backdropURL", d.backdropUrl)
        put("genres", strings(d.genres))
        d.startYear?.let { put("startYear", it) }
        d.endYear?.let { put("endYear", it) }
        put("seasons", JsonArray(d.seasons.map { buildJsonObject { put("number", it.number) } }))
        d.ageRating?.let { put("ageRating", it) }
        put("genreRefs", JsonArray(d.genreRefs.map { buildJsonObject { put("slug", it.slug); put("name", it.name) } }))
    }

    /** Ältere Daten ohne `ageRating`/`genreRefs` lassen sich weiter lesen. */
    fun decodeDetail(o: JsonObject): SeriesDetail? {
        val summary = o.obj("summary")?.let(::decodeSummary) ?: return null
        return SeriesDetail(
            summary = summary,
            description = o.str("description").orEmpty(),
            coverUrl = o.str("coverURL")?.takeUnless { SeriesSummary.isLegacyCover(it) },
            backdropUrl = o.str("backdropURL"),
            genres = o.strings("genres"),
            startYear = o.int("startYear"),
            endYear = o.int("endYear"),
            seasons = o.objects("seasons").mapNotNull { it.int("number")?.let(::SeasonRef) },
            ageRating = o.int("ageRating"),
            genreRefs = o.objects("genreRefs").mapNotNull { g ->
                val slug = g.str("slug") ?: return@mapNotNull null
                GenreRef(slug, g.str("name") ?: slug)
            },
        )
    }
}
