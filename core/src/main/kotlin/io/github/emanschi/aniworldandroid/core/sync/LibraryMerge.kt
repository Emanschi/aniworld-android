package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.library.CustomSkip
import io.github.emanschi.aniworldandroid.core.library.DISTANT_PAST
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import io.github.emanschi.aniworldandroid.core.library.FavoriteEntry
import io.github.emanschi.aniworldandroid.core.library.IntroLength
import io.github.emanschi.aniworldandroid.core.library.LanguageChoice
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import java.time.Duration
import java.time.Instant

/**
 * Reines Zusammenführen mehrerer Bibliotheks-Stände (Gegenstück zu `LibraryMerge` unter iOS): der
 * neueste Zeitstempel gewinnt, das Ergebnis hängt nicht von der Reihenfolge ab.
 *
 * - Favoriten: ein Eintrag bleibt nur, wenn `addedAt` neuer als sein Löschvermerk ist;
 * - Verlauf: pro Serie gewinnt das neueste `updatedAt`, außer ein Löschvermerk / `historyClearedAt` ist neuer;
 * - Fortschritt: pro Folge gewinnt das neuere `updatedAt` (bei Gleichstand „gesehen“, dann die größere Position);
 * - Sprachen, eigene Sprungzeiten und Intro-Dauern: der neueste Stand gewinnt, Löschvermerke löschen;
 * - `resetAt`: das neueste Zurücksetzen gewinnt, alles bis dahin fällt weg.
 */
object LibraryMerge {
    val TOMBSTONE_LIFETIME: Duration = Duration.ofDays(90)
    const val HISTORY_LIMIT = 50

    fun merge(states: List<LibraryState>, now: Instant = Instant.now()): LibraryState {
        val resetAt = states.mapNotNull { it.resetAt }.maxOrNull()
        val historyClearedAt = states.mapNotNull { it.historyClearedAt }.maxOrNull()
        val reset = resetAt ?: DISTANT_PAST
        val cleared = maxOf(historyClearedAt ?: DISTANT_PAST, reset)
        val tombstoneCutoff = maxOf(now.minus(TOMBSTONE_LIFETIME), reset)

        // Favoriten
        val favTombs = maxDates(states.map { it.favoriteTombstones })
        val bestFav = mutableMapOf<String, FavoriteEntry>()
        for (state in states) for (fav in state.favorites) {
            if (fav.addedAt <= reset) continue
            val current = bestFav[fav.id]
            if (current == null || isBetter(fav, current)) bestFav[fav.id] = fav
        }
        val favorites = bestFav.values
            .filter { it.addedAt > (favTombs[it.id] ?: DISTANT_PAST) }
            .sortedWith(compareByDescending<FavoriteEntry> { it.addedAt }.thenBy { it.id })

        // Verlauf
        val histTombs = maxDates(states.map { it.historyTombstones })
        val bestHist = mutableMapOf<String, WatchEntry>()
        for (state in states) for (entry in state.history) {
            if (entry.updatedAt <= cleared) continue
            val current = bestHist[entry.id]
            if (current == null || isBetter(entry, current)) bestHist[entry.id] = entry
        }
        val history = bestHist.values
            .filter { it.updatedAt > (histTombs[it.id] ?: DISTANT_PAST) }
            .sortedWith(compareByDescending<WatchEntry> { it.updatedAt }.thenBy { it.id })
            .take(HISTORY_LIMIT)

        // Fortschritt
        val progress = mutableMapOf<String, EpisodeProgress>()
        for (state in states) for ((id, p) in state.progress) {
            if (p.updatedAt <= reset) continue
            val current = progress[id]
            if (current == null || isBetter(p, current)) progress[id] = p
        }

        // Sprachen
        val languages = mutableMapOf<String, LanguageChoice>()
        for (state in states) for ((slug, choice) in state.languages) {
            if (resetAt != null && choice.updatedAt <= reset) continue
            val current = languages[slug]
            if (current == null || choice.updatedAt > current.updatedAt ||
                (choice.updatedAt == current.updatedAt && choice.language.key > current.language.key)
            ) {
                languages[slug] = choice
            }
        }

        // Eigene Sprungzeiten
        val skipTombs = maxDates(states.map { it.customSkipTombstones })
        val bestSkip = mutableMapOf<String, CustomSkip>()
        for (state in states) for (skip in state.customSkips) {
            if (skip.updatedAt <= reset) continue
            val current = bestSkip[skip.key]
            if (current == null || isBetter(skip, current)) bestSkip[skip.key] = skip
        }

        // Eigene Intro-Dauern: dieselben Regeln
        val lengthTombs = maxDates(states.map { it.introLengthTombstones })
        val bestLength = mutableMapOf<String, IntroLength>()
        for (state in states) for (item in state.introLengths) {
            if (item.updatedAt <= reset) continue
            val current = bestLength[item.key]
            if (current == null || compareValuesBy(item, current, { it.updatedAt }, { it.seconds }) > 0) bestLength[item.key] = item
        }

        return LibraryState(
            favorites = favorites,
            favoriteTombstones = favTombs.filterValues { it > tombstoneCutoff },
            history = history,
            historyTombstones = histTombs.filterValues { it > maxOf(tombstoneCutoff, cleared) },
            historyClearedAt = historyClearedAt,
            progress = progress,
            languages = languages,
            resetAt = resetAt,
            customSkips = bestSkip.values.filter { it.updatedAt > (skipTombs[it.key] ?: DISTANT_PAST) }.sortedBy { it.key },
            customSkipTombstones = skipTombs.filterValues { it > tombstoneCutoff },
            introLengths = bestLength.values.filter { it.updatedAt > (lengthTombs[it.key] ?: DISTANT_PAST) }.sortedBy { it.key },
            introLengthTombstones = lengthTombs.filterValues { it > tombstoneCutoff },
        )
    }

    internal fun maxDates(maps: List<Map<String, Instant>>): Map<String, Instant> {
        val result = mutableMapOf<String, Instant>()
        for (map in maps) for ((key, date) in map) {
            if (date > (result[key] ?: DISTANT_PAST)) result[key] = date
        }
        return result
    }

    private fun isBetter(a: CustomSkip, b: CustomSkip): Boolean {
        if (a.updatedAt != b.updatedAt) return a.updatedAt > b.updatedAt
        val ta = listOf(a.introStart, a.introEnd, a.outroStart, a.outroEnd).map { it ?: -1.0 }
        val tb = listOf(b.introStart, b.introEnd, b.outroStart, b.outroEnd).map { it ?: -1.0 }
        for ((x, y) in ta.zip(tb)) if (x != y) return x > y
        return false
    }

    private fun isBetter(a: FavoriteEntry, b: FavoriteEntry): Boolean {
        if (a.addedAt != b.addedAt) return a.addedAt > b.addedAt
        return a.series.title > b.series.title
    }

    private fun isBetter(a: WatchEntry, b: WatchEntry): Boolean {
        if (a.updatedAt != b.updatedAt) return a.updatedAt > b.updatedAt
        if (a.position != b.position) return a.position > b.position
        return a.episode.id > b.episode.id
    }

    private fun isBetter(a: EpisodeProgress, b: EpisodeProgress): Boolean {
        if (a.updatedAt != b.updatedAt) return a.updatedAt > b.updatedAt
        if (a.watched != b.watched) return a.watched
        if (a.position != b.position) return a.position > b.position
        return a.duration > b.duration
    }
}
