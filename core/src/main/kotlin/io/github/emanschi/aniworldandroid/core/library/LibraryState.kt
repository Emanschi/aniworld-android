package io.github.emanschi.aniworldandroid.core.library

import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.stats.StatsJson
import java.time.Instant

/** Gegenstück zu `Date.distantPast` unter iOS (Jahr 1); für fehlende Zeitstempel. */
val DISTANT_PAST: Instant = StatsJson.decodeDate(-63_114_076_800.0)

/** Bevorzugte Sprache mit dem Zeitpunkt der Wahl (der neueste Stand gewinnt). */
data class LanguageChoice(val language: StreamLanguage, val updatedAt: Instant)

/** Der synchronisierbare Teil der Bibliothek als reiner Wert (Gegenstück zu `LibraryState` unter iOS). */
data class LibraryState(
    val favorites: List<FavoriteEntry> = emptyList(),
    /** slug → Zeitpunkt, an dem der Favorit entfernt wurde. */
    val favoriteTombstones: Map<String, Instant> = emptyMap(),
    val history: List<WatchEntry> = emptyList(),
    /** slug → Zeitpunkt, an dem der Verlaufseintrag entfernt wurde. */
    val historyTombstones: Map<String, Instant> = emptyMap(),
    /** Zeitpunkt, an dem der ganze Verlauf geleert wurde. */
    val historyClearedAt: Instant? = null,
    /** Fortschritt pro `EpisodeRef.id`. */
    val progress: Map<String, EpisodeProgress> = emptyMap(),
    /** Bevorzugte Sprache pro Serie. */
    val languages: Map<String, LanguageChoice> = emptyMap(),
    /** Zeitpunkt des letzten „Alles zurücksetzen“. */
    val resetAt: Instant? = null,
    /** Eigene Intro-/Outro-Zeiten, nach [CustomSkip.key] sortiert. */
    val customSkips: List<CustomSkip> = emptyList(),
    /** key → Zeitpunkt, an dem der eigene Eintrag entfernt wurde. */
    val customSkipTombstones: Map<String, Instant> = emptyMap(),
    /** Eigene Intro-Dauern, nach [IntroLength.key] sortiert (optional, seit 0.2.0 bzw. iOS 0.6.1). */
    val introLengths: List<IntroLength> = emptyList(),
    val introLengthTombstones: Map<String, Instant> = emptyMap(),
) {
    /** Neuester Zeitstempel eines Eintrags oder Löschvermerks (ungefähr „zuletzt geändert“). */
    val latestChange: Instant?
        get() = buildList {
            addAll(favorites.map { it.addedAt })
            addAll(history.map { it.updatedAt })
            addAll(progress.values.map { it.updatedAt })
            addAll(customSkips.map { it.updatedAt })
            addAll(introLengths.map { it.updatedAt })
            addAll(introLengthTombstones.values)
            addAll(languages.values.map { it.updatedAt })
            addAll(favoriteTombstones.values)
            addAll(historyTombstones.values)
            addAll(customSkipTombstones.values)
            resetAt?.let(::add)
            historyClearedAt?.let(::add)
        }.filter { it > DISTANT_PAST }.maxOrNull()
}

/** Der synchronisierbare Stand dieser Bibliothek (Gegenstück zu `exportState`). */
fun Library.exportState(): LibraryState = LibraryState(
    favorites = favorites,
    favoriteTombstones = favoriteTombstones,
    history = history,
    historyTombstones = historyTombstones,
    historyClearedAt = historyClearedAt,
    progress = progressByEpisode,
    languages = languageBySlug.mapValues { (slug, lang) -> LanguageChoice(lang, languageTimes[slug] ?: DISTANT_PAST) },
    resetAt = resetAt,
    customSkips = customSkips.values.sortedBy { it.key },
    customSkipTombstones = customSkipTombstones,
    introLengths = introLengthList,
    introLengthTombstones = introLengthTombstones,
)

/**
 * Ersetzt die Bibliothek durch einen zusammengeführten Stand (Gegenstück zu `apply(merged:)`). Lokale
 * Einstellungen wie stummgeschaltete Hinweise bleiben. Gibt `false` zurück, wenn sich nichts ändert.
 */
fun Library.apply(state: LibraryState): Boolean {
    if (state == exportState()) return false
    favorites = state.favorites
    favoriteTombstones = state.favoriteTombstones
    history = state.history
    historyTombstones = state.historyTombstones
    historyClearedAt = state.historyClearedAt
    progressByEpisode = state.progress
    languageBySlug = state.languages.mapValues { it.value.language }
    languageTimes = state.languages.mapValues { it.value.updatedAt }
    resetAt = state.resetAt
    customSkips = state.customSkips.associateBy { it.key }
    customSkipTombstones = state.customSkipTombstones
    introLengths = state.introLengths.associateBy { it.key }
    introLengthTombstones = state.introLengthTombstones
    return true
}
