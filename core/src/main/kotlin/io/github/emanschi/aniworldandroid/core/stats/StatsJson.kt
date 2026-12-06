package io.github.emanschi.aniworldandroid.core.stats

import io.github.emanschi.aniworldandroid.core.StreamLanguage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import kotlin.math.roundToLong

/**
 * JSON der Statistik im selben Format wie die iOS-App, damit beide denselben Sync-Ordner nutzen können.
 *
 * Schlüssel wie in `WatchSession.swift` (kurz: `slug`, `ep`, `start`, …). Zeitpunkte sind wie beim
 * Standard-`JSONEncoder` von Swift Sekunden seit dem 1. 1. 2001 (UTC) als Zahl; gespeichert wird auf
 * Millisekunden genau. Das Lesen ist tolerant: Nur die kennzeichnenden Felder sind Pflicht, unbekannte
 * Sprachen werden zu `null`, alte Cover-Links fallen weg.
 */
object StatsJson {
    /** 2001-01-01T00:00:00Z in Millisekunden seit 1970 (Swifts `timeIntervalSinceReferenceDate`). */
    private const val REFERENCE_MILLIS = 978_307_200_000L

    fun encodeDate(instant: Instant): Double = (instant.toEpochMilli() - REFERENCE_MILLIS) / 1000.0

    fun decodeDate(seconds: Double): Instant = Instant.ofEpochMilli((seconds * 1000).roundToLong() + REFERENCE_MILLIS)

    // Sitzungen

    fun encodeSession(s: WatchSession): JsonObject = buildJsonObject {
        put("id", s.id)
        put("slug", s.seriesSlug)
        put("title", s.seriesTitle)
        s.coverUrl?.let { put("cover", it) }
        put("season", s.season)
        put("ep", s.episode)
        s.language?.let { put("lang", it.key) }
        put("hoster", s.hoster)
        putDate("start", s.startedAt)
        putDate("end", s.endedAt)
        put("watched", s.watchedSeconds)
        put("rate", s.playbackRate)
        put("dur", s.episodeDuration)
        put("done", s.completed)
        put("skipped", s.skippedSeconds)
        put("offline", s.wasOffline)
        put("device", s.deviceId)
        s.bytesWifi?.let { put("bw", it) }
        s.bytesCellular?.let { put("bc", it) }
    }

    fun decodeSession(o: JsonObject): WatchSession? {
        val id = o.str("id") ?: return null
        val slug = o.str("slug") ?: return null
        val start = o.date("start") ?: return null
        return WatchSession(
            id = id,
            seriesSlug = slug,
            seriesTitle = o.str("title") ?: slug,
            coverUrl = WatchSession.sanitizedCover(o.str("cover")),
            season = o.int("season") ?: 1,
            episode = o.int("ep") ?: 1,
            language = o.str("lang")?.let(StreamLanguage::fromKey),
            hoster = o.str("hoster").orEmpty(),
            startedAt = start,
            endedAt = o.date("end") ?: start,
            watchedSeconds = o.double("watched") ?: 0.0,
            playbackRate = o.double("rate") ?: 1.0,
            episodeDuration = o.double("dur") ?: 0.0,
            completed = o.bool("done") ?: false,
            skippedSeconds = o.double("skipped") ?: 0.0,
            wasOffline = o.bool("offline") ?: false,
            deviceId = o.str("device").orEmpty(),
            bytesWifi = o.long("bw"),
            bytesCellular = o.long("bc"),
        )
    }

    // Datenvolumen

    fun encodeDataUsage(e: DataUsageEntry): JsonObject = buildJsonObject {
        put("id", e.id)
        putDate("day", e.day)
        put("bw", e.wifiBytes)
        put("bc", e.cellularBytes)
        put("device", e.deviceId)
        putDate("upd", e.updatedAt)
    }

    fun decodeDataUsage(o: JsonObject): DataUsageEntry? {
        val id = o.str("id") ?: return null
        val day = o.date("day") ?: return null
        return DataUsageEntry(
            id = id,
            day = day,
            wifiBytes = o.long("bw") ?: 0,
            cellularBytes = o.long("bc") ?: 0,
            deviceId = o.str("device").orEmpty(),
            updatedAt = o.date("upd") ?: day,
        )
    }

    // Serien-Infos

    fun encodeMeta(m: SeriesMeta): JsonObject = buildJsonObject {
        put("genres", buildJsonArray { m.genres.forEach { add(JsonPrimitive(it)) } })
        m.ageRating?.let { put("ageRating", it) }
        putDate("updatedAt", m.updatedAt)
    }

    fun decodeMeta(o: JsonObject): SeriesMeta? {
        val updated = o.date("updatedAt") ?: return null
        val genres = (o["genres"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            ?: return null
        return SeriesMeta(genres, o.int("ageRating"), updated)
    }

    // Gesamtstand

    fun encodeState(state: StatsState): String = buildJsonObject {
        put("sessions", JsonArray(state.sessions.map(::encodeSession)))
        put("seriesMeta", JsonObject(state.seriesMeta.mapValues { encodeMeta(it.value) }))
        state.resetAt?.let { putDate("resetAt", it) }
        put("dataUsage", JsonArray(state.dataUsage.map(::encodeDataUsage)))
        state.restoredAt?.let { putDate("restoredAt", it) }
    }.toString()

    /** Liest einen Stand; null, wenn der Text kein JSON-Objekt ist. Kaputte Einträge werden übersprungen. */
    fun decodeState(json: String): StatsState? {
        val o = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
        return StatsState(
            sessions = o.objects("sessions").mapNotNull(::decodeSession),
            seriesMeta = (o["seriesMeta"] as? JsonObject).orEmpty()
                .mapNotNull { (slug, v) -> (v as? JsonObject)?.let(::decodeMeta)?.let { slug to it } }
                .toMap(),
            resetAt = o.date("resetAt"),
            dataUsage = o.objects("dataUsage").mapNotNull(::decodeDataUsage),
            restoredAt = o.date("restoredAt"),
        )
    }

    private fun JsonObjectBuilder.putDate(key: String, instant: Instant) {
        put(key, encodeDate(instant))
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

    private fun JsonObject.str(key: String): String? = primitive(key)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String): JsonPrimitive? = primitive(key)?.takeUnless { it.isString }

    private fun JsonObject.int(key: String): Int? = number(key)?.intOrNull

    private fun JsonObject.long(key: String): Long? = number(key)?.longOrNull

    private fun JsonObject.double(key: String): Double? = number(key)?.doubleOrNull

    private fun JsonObject.bool(key: String): Boolean? = number(key)?.booleanOrNull

    private fun JsonObject.date(key: String): Instant? = double(key)?.let(::decodeDate)

    private fun JsonObject.objects(key: String): List<JsonObject> =
        (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
}
