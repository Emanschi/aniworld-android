package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import io.github.emanschi.aniworldandroid.core.library.DISTANT_PAST
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import java.time.Instant

// Reine Logik hinter dem Abgleich der Einstellungen (Gegenstück zu `SettingsMerge.swift`, gleiches Format).

/** Wert einer Einstellung. */
sealed interface SettingValue {
    data class Bool(val value: Boolean) : SettingValue
    data class Number(val value: Int) : SettingValue
    data class Text(val value: String) : SettingValue
    data class Items(val value: List<String>) : SettingValue
}

/** Eine Einstellung mit dem Zeitpunkt ihrer Änderung (die letzte Änderung gewinnt). */
data class SettingEntry(val value: SettingValue, val updatedAt: Instant) {
    companion object {
        /** Vor dem Abgleich gesetzt, Zeitpunkt unbekannt: weicht jedem datierten Wert. */
        val UNDATED: Instant = DISTANT_PAST
    }
}

/** Welche Werte eine abgeglichene Einstellung haben darf; alles andere wird ignoriert. */
class SyncedSetting(val key: String, private val accept: (SettingValue) -> Boolean) {
    fun accepts(value: SettingValue): Boolean = accept(value)

    companion object {
        fun bool(key: String) = SyncedSetting(key) { it is SettingValue.Bool }
        fun int(key: String, range: IntRange) = SyncedSetting(key) { it is SettingValue.Number && it.value in range }
        fun text(key: String, allowed: Collection<String>? = null) =
            SyncedSetting(key) { it is SettingValue.Text && (allowed == null || it.value in allowed) }
        fun items(key: String, allowed: Collection<String>? = null) =
            SyncedSetting(key) { it is SettingValue.Items && it.value.isNotEmpty() && (allowed == null || allowed.containsAll(it.value)) }
    }
}

object SettingsMerge {
    /** Datiert die Änderungen seit [known]. Ohne [known] (erster Start mit dieser Version) bleiben die Werte undatiert. */
    fun track(current: Map<String, SettingValue>, known: Map<String, SettingEntry>?, now: Instant): Map<String, SettingEntry> {
        if (known == null) return current.mapValues { SettingEntry(it.value, SettingEntry.UNDATED) }
        val out = known.toMutableMap()
        for ((key, value) in current) {
            val old = known[key]
            if (old?.value == value) continue
            // Immer neuer als der ersetzte Wert, auch wenn der von einem Gerät mit vorgehender Uhr kam.
            val floor = old?.updatedAt?.plusMillis(1) ?: SettingEntry.UNDATED
            out[key] = SettingEntry(value, maxOf(now, floor))
        }
        return out
    }

    /**
     * Neueste Änderung pro Schlüssel. Was danach noch undatiert ist, gibt es sonst nirgends und bekommt [now]:
     * Das erste Gerät gibt den Startwert vor, ein späteres überschreibt ihn nicht.
     */
    fun merge(
        local: Map<String, SettingEntry>,
        remote: List<Map<String, SettingEntry>>,
        settings: List<SyncedSetting>,
        now: Instant,
        complete: Boolean = true,
    ): Map<String, SettingEntry> {
        val out = local.toMutableMap()
        for ((key, entry) in newest(remote, settings)) {
            val own = out[key]
            if (own == null || isNewer(entry, own)) out[key] = entry
        }
        if (!complete) return out
        return out.mapValues { (_, e) -> if (e.updatedAt == SettingEntry.UNDATED) e.copy(updatedAt = now) else e }
    }

    /** „Ordner übernehmen“: die anderen Geräte gewinnen; was sie nicht haben, bleibt. */
    fun adopt(local: Map<String, SettingEntry>, remote: List<Map<String, SettingEntry>>, settings: List<SyncedSetting>) =
        local + newest(remote, settings)

    /** „Dieses Gerät behalten“: die lokalen Werte werden die neuesten. */
    fun assertLocal(local: Map<String, SettingEntry>, over: List<Map<String, SettingEntry>>, now: Instant): Map<String, SettingEntry> {
        val newestRemote = over.flatMap { m -> m.values.map { it.updatedAt } }.maxOrNull()
        val stamp = if (newestRemote == null) now else maxOf(now, newestRemote.plusMillis(1))
        return local.mapValues { it.value.copy(updatedAt = stamp) }
    }

    private fun newest(remote: List<Map<String, SettingEntry>>, settings: List<SyncedSetting>): Map<String, SettingEntry> {
        val out = mutableMapOf<String, SettingEntry>()
        for (setting in settings) for (entry in remote.mapNotNull { it[setting.key] }) {
            if (!setting.accepts(entry.value)) continue
            val best = out[setting.key]
            if (best == null || isNewer(entry, best)) out[setting.key] = entry
        }
        return out
    }

    private fun isNewer(a: SettingEntry, b: SettingEntry): Boolean =
        if (a.updatedAt != b.updatedAt) a.updatedAt > b.updatedAt else order(a.value) > order(b.value)

    /** Nur für gleiche Zeitpunkte; dieselbe Schreibweise wie unter iOS, damit beide gleich entscheiden. */
    private fun order(v: SettingValue): String = when (v) {
        is SettingValue.Bool -> "bool(${v.value})"
        is SettingValue.Number -> "int(${v.value})"
        is SettingValue.Text -> "text(\"${v.value}\")"
        is SettingValue.Items -> v.value.joinToString(", ", "list([", "])") { "\"$it\"" }
    }
}

object SettingsJson {
    fun encodeText(entries: Map<String, SettingEntry>): String = encode(entries).toString()

    fun encode(entries: Map<String, SettingEntry>): JsonObject = JsonObject(entries.mapValues { (_, e) ->
        buildJsonObject {
            put("value", encodeValue(e.value))
            putDate("updatedAt", e.updatedAt)
        }
    })

    /** Kaputte Einträge werden übersprungen. */
    fun decode(o: JsonObject?): Map<String, SettingEntry> = o.orEmpty().mapNotNull { (key, element) ->
        val e = element as? JsonObject ?: return@mapNotNull null
        val value = decodeValue(e["value"]) ?: return@mapNotNull null
        key to SettingEntry(value, e.date("updatedAt") ?: return@mapNotNull null)
    }.toMap()

    fun decode(text: String): Map<String, SettingEntry>? =
        (runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject)?.let(::decode)

    private fun encodeValue(v: SettingValue): JsonElement = when (v) {
        is SettingValue.Bool -> JsonPrimitive(v.value)
        is SettingValue.Number -> JsonPrimitive(v.value)
        is SettingValue.Text -> JsonPrimitive(v.value)
        is SettingValue.Items -> JsonArray(v.value.map(::JsonPrimitive))
    }

    private fun decodeValue(e: JsonElement?): SettingValue? = when {
        e is JsonArray -> e.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }.let(SettingValue::Items)
        e !is JsonPrimitive -> null
        e.isString -> SettingValue.Text(e.content)
        e.booleanOrNull != null -> SettingValue.Bool(e.booleanOrNull!!)
        else -> e.intOrNull?.let(SettingValue::Number)
    }
}
