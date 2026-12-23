package io.github.emanschi.aniworldandroid.core.download

import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.json.ModelJson
import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.int
import io.github.emanschi.aniworldandroid.core.json.ModelJson.obj
import io.github.emanschi.aniworldandroid.core.json.ModelJson.objects
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import io.github.emanschi.aniworldandroid.core.json.ModelJson.strings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/** Nachladen einer Serie. [season]/[number]: wo es eingeschaltet wurde; gilt, bis danach etwas aus der Serie gesehen wird. */
data class RefillEntry(val series: SeriesSummary, val season: Int, val number: Int, val since: Instant)

/** Stand des Nachladens. [skipped]: ungesehene Folgen, die von Hand gelöscht wurden; sie kommen nicht von selbst wieder. */
data class RefillState(val series: Map<String, RefillEntry> = emptyMap(), val skipped: Set<String> = emptySet()) {
    fun encode(): String = buildJsonObject {
        put("series", JsonArray(series.values.map { e ->
            buildJsonObject {
                put("series", ModelJson.encode(e.series))
                put("season", e.season)
                put("number", e.number)
                putDate("since", e.since)
            }
        }))
        put("skipped", ModelJson.strings(skipped.sorted()))
    }.toString()

    companion object {
        fun decode(text: String): RefillState? {
            val o = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
            val entries = o.objects("series").mapNotNull { e ->
                val series = e.obj("series")?.let(ModelJson::decodeSummary) ?: return@mapNotNull null
                RefillEntry(series, e.int("season") ?: return@mapNotNull null, e.int("number") ?: return@mapNotNull null, e.date("since") ?: Instant.EPOCH)
            }
            return RefillState(entries.associateBy { it.series.slug }, o.strings("skipped").toSet())
        }
    }
}
