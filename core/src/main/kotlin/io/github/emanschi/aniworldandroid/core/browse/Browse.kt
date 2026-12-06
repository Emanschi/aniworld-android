package io.github.emanschi.aniworldandroid.core.browse

import io.github.emanschi.aniworldandroid.core.SeriesSummary
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Ein Buchstabe im A–Z-Katalog. */
data class AlphaSection(val letter: String, val items: List<SeriesSummary>)

/** Hilfen für Suche und Katalog (Gegenstück zur Logik in `SearchViewModel` und `AllSeriesViewModel`). */
object Browse {
    private val collator: Collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.SECONDARY }

    /** Anfangsbuchstabe ohne Akzente („Ä“ → „A“); Ziffern und Zeichen → „#“. */
    fun letter(title: String): String {
        val first = title.trim().firstOrNull() ?: return "#"
        val folded = Normalizer.normalize(first.toString(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .uppercase(Locale.GERMAN)
        return if (folded.length == 1 && folded[0] in 'A'..'Z') folded else "#"
    }

    /** Alphabetisch sortiert („#“ zuerst), optional nach Titel gefiltert. */
    fun alphaSections(all: List<SeriesSummary>, filter: String = ""): List<AlphaSection> {
        val needle = filter.trim()
        val source = if (needle.isEmpty()) all else all.filter { it.title.contains(needle, ignoreCase = true) }
        val buckets = source.sortedWith { a, b -> collator.compare(a.title, b.title) }.groupBy { letter(it.title) }
        return buckets.keys.sortedWith(compareBy<String> { it != "#" }.thenBy { it })
            .map { AlphaSection(it, buckets.getValue(it)) }
    }

    /**
     * Serien, die in allen Genre-Listen vorkommen (Reihenfolge der ersten Liste),
     * optional nach Titel gefiltert.
     */
    fun intersect(lists: List<List<SeriesSummary>>, query: String = ""): List<SeriesSummary> {
        if (lists.isEmpty()) return emptyList()
        var result = lists.first()
        for (other in lists.drop(1)) {
            val slugs = other.mapTo(HashSet()) { it.slug }
            result = result.filter { it.slug in slugs }
        }
        val needle = query.trim()
        return if (needle.isEmpty()) result else result.filter { it.title.contains(needle, ignoreCase = true) }
    }

    /** Neue Suchbegriffe vorne, ohne Doppelte (Groß-/Kleinschreibung egal), höchstens 10; kürzer als 2 Zeichen wird ignoriert. */
    fun rememberSearch(recents: List<String>, term: String): List<String> {
        val t = term.trim()
        if (t.length < 2) return recents
        return (listOf(t) + recents.filterNot { it.equals(t, ignoreCase = true) }).take(10)
    }
}
