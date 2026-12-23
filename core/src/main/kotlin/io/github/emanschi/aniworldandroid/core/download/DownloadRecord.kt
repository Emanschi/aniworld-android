package io.github.emanschi.aniworldandroid.core.download

import io.github.emanschi.aniworldandroid.core.json.ModelJson.bool
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.json.ModelJson
import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.obj
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import io.github.emanschi.aniworldandroid.core.json.ModelJson.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/** Eine gewünschte bzw. heruntergeladene Folge (Gegenstück zu `DownloadJob`/`DownloadRecord`). */
data class DownloadRecord(
    val series: SeriesSummary,
    val episode: EpisodeRef,
    val language: StreamLanguage?,
    val addedAt: Instant,
    /** Von selbst nachgeladen: nur ohne getaktete Verbindung, egal was eingestellt ist. */
    val onlyOnWifi: Boolean = false,
) {
    val id: String get() = episode.id
}

/** Gruppe für die Downloads-Ansicht: eine Serie mit ihren Folgen in Staffel-/Folgen-Reihenfolge. */
data class DownloadGroup(val series: SeriesSummary, val records: List<DownloadRecord>)

object Downloads {
    /** Nach Serie gruppiert (zuletzt hinzugefügte Serie zuerst), Folgen nach Staffel und Nummer. */
    fun grouped(records: List<DownloadRecord>): List<DownloadGroup> =
        records.groupBy { it.series.slug }.values
            .sortedByDescending { list -> list.maxOf { it.addedAt } }
            .map { list ->
                DownloadGroup(
                    series = list.maxBy { it.addedAt }.series,
                    records = list.sortedWith(compareBy({ seasonOrder(it.episode.season) }, { it.episode.number })),
                )
            }

    /** Filme (Staffel 0) nach den Staffeln. */
    private fun seasonOrder(season: Int) = if (season == 0) Int.MAX_VALUE else season

    /** Neue Einträge für [episodes], ohne schon vorhandene oder angekündigte Folgen. */
    fun adding(
        existing: List<DownloadRecord>,
        series: SeriesSummary,
        episodes: List<EpisodeRef>,
        language: StreamLanguage?,
        now: Instant,
        onlyOnWifi: Boolean = false,
    ): List<DownloadRecord> {
        val known = existing.mapTo(HashSet()) { it.id }
        return episodes.filter { !it.isUpcoming && known.add(it.id) }
            .mapIndexed { i, e -> DownloadRecord(series, e, language, now.plusMillis(i.toLong()), onlyOnWifi) }
    }
}

/** `downloads.json`: die Liste der Download-Einträge. */
object DownloadsJson {
    fun encode(records: List<DownloadRecord>): String = JsonArray(records.map { r ->
        buildJsonObject {
            put("series", ModelJson.encode(r.series))
            put("episode", ModelJson.encode(r.episode))
            r.language?.let { put("language", it.key) }
            putDate("addedAt", r.addedAt)
            if (r.onlyOnWifi) put("onlyOnWifi", true)
        }
    }).toString()

    /** null, wenn der Inhalt keine Liste ist; kaputte Einträge werden übersprungen. */
    fun decode(text: String): List<DownloadRecord>? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return null
        return root.filterIsInstance<JsonObject>().mapNotNull { o ->
            val series = o.obj("series")?.let(ModelJson::decodeSummary) ?: return@mapNotNull null
            val episode = o.obj("episode")?.let(ModelJson::decodeEpisode) ?: return@mapNotNull null
            DownloadRecord(series, episode, ModelJson.language(o.str("language")), o.date("addedAt") ?: Instant.EPOCH, o.bool("onlyOnWifi") ?: false)
        }
    }

    /** Header eines Streams als Zusatzdaten der Download-Anfrage (für Fortsetzungen nach einem Neustart). */
    fun encodeHeaders(headers: Map<String, String>): ByteArray =
        JsonObject(headers.mapValues { JsonPrimitive(it.value) }).toString().toByteArray()

    fun decodeHeaders(data: ByteArray?): Map<String, String> {
        if (data == null || data.isEmpty()) return emptyMap()
        val o = runCatching { Json.parseToJsonElement(String(data)) }.getOrNull() as? JsonObject ?: return emptyMap()
        return o.keys.mapNotNull { k -> o.str(k)?.let { k to it } }.toMap()
    }
}
