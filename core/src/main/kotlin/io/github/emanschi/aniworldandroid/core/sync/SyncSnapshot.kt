package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.json.ModelJson
import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.int
import io.github.emanschi.aniworldandroid.core.json.ModelJson.obj
import io.github.emanschi.aniworldandroid.core.json.ModelJson.objects
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import io.github.emanschi.aniworldandroid.core.json.ModelJson.str
import io.github.emanschi.aniworldandroid.core.library.DISTANT_PAST
import io.github.emanschi.aniworldandroid.core.library.LanguageChoice
import io.github.emanschi.aniworldandroid.core.library.LibraryJson
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.stats.StatsJson
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * Was ein Gerät nach `.aniworld-sync/devices/<deviceID>.json` schreibt (Gegenstück zu `SyncSnapshot` unter
 * iOS, gleiches Format, sodass Android- und iOS-Geräte denselben Ordner nutzen können).
 */
data class SyncSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val deviceId: String,
    val deviceName: String,
    val writtenAt: Instant,
    val state: LibraryState,
    /** Nur die auf diesem Gerät aufgezeichneten Sitzungen (jedes Gerät schreibt seine eigenen). */
    val stats: StatsState = StatsState(),
    /** App-Einstellungen nach Schlüssel (siehe [SettingsMerge]); nicht Teil von „Alles zurücksetzen“. */
    val settings: Map<String, SettingEntry> = emptyMap(),
) {
    companion object {
        /** Bleibt 1: Statistik, Intro-Dauern und Einstellungen sind optionale Ergänzungen. */
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/** Ein Gerät, das einen Stand in den Ordner geschrieben hat. */
data class SyncDevice(val id: String, val name: String, val writtenAt: Instant)

object SyncSnapshotJson {
    fun encode(s: SyncSnapshot): String = buildJsonObject {
        val st = s.state
        put("schemaVersion", s.schemaVersion)
        put("deviceID", s.deviceId)
        put("deviceName", s.deviceName)
        putDate("writtenAt", s.writtenAt)
        put("favorites", JsonArray(st.favorites.map(LibraryJson::encodeFavorite)))
        put("favoriteTombstones", dates(st.favoriteTombstones))
        put("history", JsonArray(st.history.map(LibraryJson::encodeWatch)))
        put("historyTombstones", dates(st.historyTombstones))
        st.historyClearedAt?.let { putDate("historyClearedAt", it) }
        put("progress", JsonObject(st.progress.mapValues { LibraryJson.encodeProgress(it.value) }))
        put("languages", JsonObject(st.languages.mapValues { (_, c) ->
            buildJsonObject {
                put("language", c.language.key)
                putDate("updatedAt", c.updatedAt)
            }
        }))
        st.resetAt?.let { putDate("resetAt", it) }
        put("customSkips", JsonArray(st.customSkips.map(LibraryJson::encodeSkip)))
        put("customSkipTombstones", dates(st.customSkipTombstones))
        put("introLengths", JsonArray(st.introLengths.map(LibraryJson::encodeIntroLength)))
        put("introLengthTombstones", dates(st.introLengthTombstones))
        put("statsSessions", JsonArray(s.stats.sessions.map(StatsJson::encodeSession)))
        put("statsSeriesMeta", JsonObject(s.stats.seriesMeta.mapValues { StatsJson.encodeMeta(it.value) }))
        s.stats.resetAt?.let { putDate("statsResetAt", it) }
        s.stats.restoredAt?.let { putDate("statsRestoredAt", it) }
        put("statsDataUsage", JsonArray(s.stats.dataUsage.map(StatsJson::encodeDataUsage)))
        put("settings", SettingsJson.encode(s.settings))
    }.toString()

    /** null, wenn Pflichtfelder fehlen oder der Text kein JSON-Objekt ist. */
    fun decode(json: String): SyncSnapshot? {
        val o = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
        val version = o.int("schemaVersion") ?: return null
        val deviceId = o.str("deviceID") ?: return null
        val state = LibraryState(
            favorites = o.objects("favorites").mapNotNull(LibraryJson::decodeFavorite),
            favoriteTombstones = readDates(o.obj("favoriteTombstones")),
            history = o.objects("history").mapNotNull(LibraryJson::decodeWatch),
            historyTombstones = readDates(o.obj("historyTombstones")),
            historyClearedAt = o.date("historyClearedAt"),
            progress = o.obj("progress").orEmpty()
                .mapNotNull { (id, v) -> (v as? JsonObject)?.let { runCatching { LibraryJson.decodeProgress(it) }.getOrNull() }?.let { id to it } }
                .toMap(),
            languages = o.obj("languages").orEmpty().mapNotNull { (slug, v) ->
                val c = v as? JsonObject ?: return@mapNotNull null
                val lang = ModelJson.language(c.str("language")) ?: return@mapNotNull null
                slug to LanguageChoice(lang, c.date("updatedAt") ?: DISTANT_PAST)
            }.toMap(),
            resetAt = o.date("resetAt"),
            customSkips = o.objects("customSkips").mapNotNull(LibraryJson::decodeSkip),
            customSkipTombstones = readDates(o.obj("customSkipTombstones")),
            introLengths = o.objects("introLengths").mapNotNull(LibraryJson::decodeIntroLength),
            introLengthTombstones = readDates(o.obj("introLengthTombstones")),
        )
        val stats = StatsState(
            sessions = o.objects("statsSessions").mapNotNull(StatsJson::decodeSession),
            seriesMeta = o.obj("statsSeriesMeta").orEmpty()
                .mapNotNull { (slug, v) -> (v as? JsonObject)?.let(StatsJson::decodeMeta)?.let { slug to it } }
                .toMap(),
            resetAt = o.date("statsResetAt"),
            dataUsage = o.objects("statsDataUsage").mapNotNull(StatsJson::decodeDataUsage),
            restoredAt = o.date("statsRestoredAt"),
        )
        return SyncSnapshot(version, deviceId, o.str("deviceName").orEmpty(), o.date("writtenAt") ?: DISTANT_PAST, state, stats, SettingsJson.decode(o.obj("settings")))
    }

    private fun dates(map: Map<String, Instant>) = JsonObject(map.mapValues { JsonPrimitive(StatsJson.encodeDate(it.value)) })

    private fun readDates(o: JsonObject?): Map<String, Instant> =
        o.orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toDoubleOrNull()?.let { k to StatsJson.decodeDate(it) } }.toMap()
}
