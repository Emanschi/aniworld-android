package io.github.emanschi.aniworldandroid.core.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Ein Eintrag aus `patchnotes.json` (Gegenstück zu `PatchNoteEntry`). */
data class PatchNoteEntry(
    val version: String,
    val date: String,
    val notes: List<String>,
    /** Die zwei bis vier wichtigsten Änderungen; der Rest klappt darunter auf. */
    val highlights: List<String> = emptyList(),
)

object PatchNotes {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): List<PatchNoteEntry> =
        (json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val version = (obj["version"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            PatchNoteEntry(
                version = version,
                date = (obj["date"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                notes = (obj["notes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                highlights = (obj["highlights"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }

    /** Ergebnis von [pending]: neue Punkte (oder `null`) und die Menge aller nun gesehenen Punkte. */
    data class Pending(val entries: List<PatchNoteEntry>?, val seen: Set<String>)

    /**
     * Die noch nicht gesehenen Punkte, nach Version gruppiert. Gezählt wird pro Punkt, nicht pro Build:
     * ein Build ohne neue Punkte zeigt nichts. Bei einer Neuinstallation ([wasInstalled] = false) wird
     * alles als gesehen markiert und nichts gezeigt.
     */
    fun pending(all: List<PatchNoteEntry>, seen: Set<String>, wasInstalled: Boolean): Pending {
        val keys = all.flatMap { entry -> entry.notes.map { key(entry.version, it) } }
        val allSeen = seen + keys
        if (!wasInstalled) return Pending(null, allSeen)
        val fresh = all.mapNotNull { entry ->
            val notes = entry.notes.filter { key(entry.version, it) !in seen }
            if (notes.isEmpty()) null else {
                // Kamen zu einem Eintrag nur ein paar Punkte dazu, werden genau diese gezeigt.
                entry.copy(notes = notes, highlights = if (notes.size == entry.notes.size) entry.highlights else emptyList())
            }
        }
        return Pending(fresh.ifEmpty { null }, allSeen)
    }

    private fun key(version: String, note: String) = "$version|$note"
}
