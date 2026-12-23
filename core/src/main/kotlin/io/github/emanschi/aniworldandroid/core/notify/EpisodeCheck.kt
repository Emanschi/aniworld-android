package io.github.emanschi.aniworldandroid.core.notify

import io.github.emanschi.aniworldandroid.core.json.ModelJson
import io.github.emanschi.aniworldandroid.core.json.ModelJson.strings
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.obj
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * Lokaler Stand einer Favoriten-Serie (Gegenstück zu `EpisodeSnapshotEntry`): Staffelnummer (0 = Filme)
 * auf Anzahl erschienener Folgen. `-1` heißt: Staffel bekannt, Anzahl nicht erfasst.
 */
data class EpisodeSnapshot(
    val counts: Map<Int, Int>,
    val checkedAt: Instant,
    /** Neue Folgen (IDs), seit die Serie zuletzt geöffnet wurde; für die Markierung am Cover. */
    val unseen: List<String> = emptyList(),
)

/** Vergleich einer Serie mit ihrem letzten Stand (Logik aus `EpisodeWatcher.checkSeries`). */
object EpisodeCheck {
    data class Result(val snapshot: EpisodeSnapshot, val newEpisodes: List<EpisodeRef>)

    /**
     * Geprüft werden die höchste Staffel, die Filme und jede bisher unbekannte Staffel. Beim ersten Mal
     * ([previous] = null) wird nur der Stand gemerkt. Angekündigte Folgen zählen erst, wenn sie erschienen sind.
     */
    suspend fun check(
        previous: EpisodeSnapshot?,
        seasonNumbers: List<Int>,
        now: Instant,
        fetch: suspend (Int) -> List<EpisodeRef>,
    ): Result? {
        if (seasonNumbers.isEmpty()) return null
        val counts = previous?.counts.orEmpty().toMutableMap()
        val isBaseline = previous == null
        val toFetch = sortedSetOf<Int>()
        seasonNumbers.filter { it > 0 }.maxOrNull()?.let { toFetch += it }
        if (0 in seasonNumbers) toFetch += 0
        if (!isBaseline) seasonNumbers.filter { it !in counts }.forEach { toFetch += it }

        val found = mutableListOf<EpisodeRef>()
        for (number in toFetch) {
            val episodes = fetch(number).filter { !it.isUpcoming }.sortedBy { it.number }
            val old = counts[number]
            when {
                old != null && old >= 0 -> if (episodes.size > old) found += episodes.drop(old)
                old == null && !isBaseline -> found += episodes
            }
            counts[number] = episodes.size
        }
        for (number in seasonNumbers) if (number !in counts) counts[number] = -1
        val unseen = (previous?.unseen.orEmpty() + found.map { it.id }).distinct()
        return Result(EpisodeSnapshot(counts, now, unseen), found)
    }

    // ---- JSON (Datei `episode-watch.json`, wird nicht synchronisiert) ----

    fun encode(entries: Map<String, EpisodeSnapshot>): String = buildJsonObject {
        for ((slug, entry) in entries) {
            put(slug, buildJsonObject {
                put("counts", buildJsonObject { entry.counts.forEach { (k, v) -> put(k.toString(), v) } })
                putDate("checkedAt", entry.checkedAt)
                if (entry.unseen.isNotEmpty()) put("unseen", ModelJson.strings(entry.unseen))
            })
        }
    }.toString()

    fun decode(text: String): Map<String, EpisodeSnapshot> {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
        return root.mapNotNull { (slug, value) ->
            val o = value as? JsonObject ?: return@mapNotNull null
            val counts = o.obj("counts").orEmpty().mapNotNull { (k, v) ->
                val season = k.toIntOrNull() ?: return@mapNotNull null
                val count = (v as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                season to count
            }.toMap()
            slug to EpisodeSnapshot(counts, o.date("checkedAt") ?: Instant.EPOCH, o.strings("unseen"))
        }.toMap()
    }
}
