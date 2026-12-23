package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.library.DISTANT_PAST
import io.github.emanschi.aniworldandroid.core.library.LibraryState
import io.github.emanschi.aniworldandroid.core.stats.StatsMerge
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import java.time.Instant

// Reine Logik hinter der Rückfrage „Gespeicherte Stände unterscheiden sich“ (Gegenstück zu
// `SyncConflict.swift` unter iOS).

/** Was der User wählen kann, wenn sich der Stand dieses Geräts und der des Ordners unterscheiden. */
enum class SyncConflictChoice {
    /** Dieses Gerät gibt den Stand vor; die anderen übernehmen ihn. */
    KeepLocal,

    /** Die lokalen Daten werden durch den Stand der anderen Geräte ersetzt. */
    AdoptRemote,

    /** Normales Zusammenführen (Standard). */
    Merge,
}

/** Kurzbeschreibung einer Seite für die Rückfrage. */
data class SyncStateSummary(
    val favorites: Int = 0,
    val history: Int = 0,
    /** Folgen mit Position oder als gesehen markiert. */
    val episodesWithProgress: Int = 0,
    val customSkips: Int = 0,
    val statsSessions: Int = 0,
    val lastChanged: Instant? = null,
    val deviceName: String? = null,
) {
    companion object {
        fun of(state: LibraryState, stats: StatsState, deviceName: String?, lastChanged: Instant? = null) = SyncStateSummary(
            favorites = state.favorites.size,
            history = state.history.size,
            episodesWithProgress = state.progress.values.count { it.watched || it.position > 0 },
            customSkips = state.customSkips.size + state.introLengths.size,
            statsSessions = stats.sessions.size,
            lastChanged = lastChanged ?: state.latestChange,
            deviceName = deviceName,
        )
    }
}

/** Lokale Daten, die ein Zusammenführen entfernen oder zurückdrehen würde. */
data class SyncLosses(
    val favorites: Int = 0,
    val history: Int = 0,
    /** Fortschritt, der verschwinden würde. */
    val progressRemoved: Int = 0,
    /** Fortschritt, der zurückginge (gesehen → nicht gesehen oder deutlich frühere Position). */
    val progressBackwards: Int = 0,
    val customSkips: Int = 0,
    val statsSessions: Int = 0,
) {
    val total: Int get() = favorites + history + progressRemoved + progressBackwards + customSkips + statsSessions
    val isEmpty: Boolean get() = total == 0
}

/** Warum ein Zusammenführen nicht still angewendet werden darf. */
sealed class SyncReason(val text: String) {
    data object RemoteReset : SyncReason("Ein anderes Gerät hat alle Daten zurückgesetzt.")
    data object HistoryCleared : SyncReason("Ein anderes Gerät hat den Verlauf geleert.")
    data object StatsReset : SyncReason("Ein anderes Gerät hat die Statistik zurückgesetzt.")
    data object FutureTimestamp : SyncReason("Ein anderes Gerät meldet eine Änderung aus der Zukunft (Uhrzeit falsch eingestellt?).")
    data object Unexplained : SyncReason("Daten würden ohne einzelne Löschung entfernt.")
    data class TooMany(val what: String, val count: Int) : SyncReason("Auf einmal wären $count $what betroffen.")
    data object Wholesale : SyncReason("Dieses Gerät würde fast vollständig geleert.")
}

data class SyncPlan(
    val merged: LibraryState,
    val mergedStats: StatsState,
    val losses: SyncLosses,
    val reasons: List<SyncReason>,
    val local: SyncStateSummary,
    val remote: SyncStateSummary,
) {
    /** Das Zusammenführen würde lokale Daten so ändern, dass der User es bestätigen soll. */
    val needsDecision: Boolean get() = reasons.isNotEmpty()
}

object SyncPlanner {
    /** Eine um weniger als so viele Sekunden zurückgegangene Position gilt als normal. */
    const val BACKWARDS_TOLERANCE = 60.0

    /** Löschvermerke dürfen so weit vor „jetzt“ liegen (Uhrzeit-Unterschiede zwischen Geräten). */
    const val CLOCK_TOLERANCE_SECONDS = 120L
    const val FAVORITES_THRESHOLD = 5
    const val HISTORY_THRESHOLD = 10
    const val PROGRESS_THRESHOLD = 10
    const val CUSTOM_SKIPS_THRESHOLD = 3
    const val STATS_SESSIONS_THRESHOLD = 20

    /** Lokale Daten mit mindestens so vielen Einträgen gelten als „geleert“, wenn danach nichts übrig ist. */
    const val WHOLESALE_MIN_ITEMS = 3

    /** Berechnet das Zusammenführen OHNE es anzuwenden und beschreibt, was es lokal ändern würde. */
    fun plan(
        local: LibraryState,
        localStats: StatsState,
        localDeviceName: String,
        remote: List<SyncSnapshot>,
        now: Instant = Instant.now(),
    ): SyncPlan {
        val remoteStates = remote.map { it.state }
        val remoteStats = remote.map { it.stats }
        val merged = LibraryMerge.merge(listOf(local) + remoteStates, now)
        val mergedStats = StatsMerge.merge(listOf(localStats) + remoteStats, now)
        val losses = losses(local, merged, localStats, mergedStats)
        val reasons = reasons(local, merged, losses, remoteStates, remoteStats, now)

        val remoteOnly = LibraryMerge.merge(remoteStates, now)
        val remoteOnlyStats = StatsMerge.merge(remoteStats, now)
        val newest = remote.maxByOrNull { it.writtenAt }
        val newestName = newest?.let { it.deviceName.ifEmpty { "Unbekanntes Gerät" } }
        val remoteSummary = SyncStateSummary.of(remoteOnly, remoteOnlyStats, newestName, newest?.writtenAt)
        return SyncPlan(merged, mergedStats, losses, reasons, SyncStateSummary.of(local, localStats, localDeviceName), remoteSummary)
    }

    /** Lokale Daten, die in [local] vorhanden sind und in [merged] fehlen oder zurückgedreht sind. */
    fun losses(local: LibraryState, merged: LibraryState, localStats: StatsState, mergedStats: StatsState): SyncLosses {
        val mergedFavorites = merged.favorites.map { it.id }.toSet()
        val mergedHistory = merged.history.map { it.id }.toSet()
        var removed = 0
        var backwards = 0
        for ((id, p) in local.progress) {
            if (!p.watched && p.position <= 0) continue
            val m = merged.progress[id]
            if (m == null) {
                removed++
                continue
            }
            if ((p.watched && !m.watched) || (!m.watched && m.position + BACKWARDS_TOLERANCE < p.position)) backwards++
        }
        val mergedSkips = merged.customSkips.map { it.key }.toSet()
        val mergedLengths = merged.introLengths.map { it.key }.toSet()
        val mergedSessions = mergedStats.sessions.map { it.id }.toSet()
        return SyncLosses(
            favorites = local.favorites.count { it.id !in mergedFavorites },
            history = local.history.count { it.id !in mergedHistory },
            progressRemoved = removed,
            progressBackwards = backwards,
            customSkips = local.customSkips.count { it.key !in mergedSkips } + local.introLengths.count { it.key !in mergedLengths },
            statsSessions = localStats.sessions.count { it.id !in mergedSessions },
        )
    }

    private enum class Cause { Tombstone, Future, Other }

    /**
     * Entscheidet, ob die Verluste normale Einzeländerungen eines anderen Geräts sind (still) oder der User
     * gefragt werden muss. Gibt die Gründe zurück (leer = still anwenden).
     */
    fun reasons(
        local: LibraryState,
        merged: LibraryState,
        losses: SyncLosses,
        remote: List<LibraryState>,
        remoteStats: List<StatsState>,
        now: Instant,
    ): List<SyncReason> {
        if (losses.isEmpty) return emptyList()
        val out = mutableListOf<SyncReason>()
        fun add(r: SyncReason) { if (r !in out) out += r }
        val limit = now.plusSeconds(CLOCK_TOLERANCE_SECONDS)

        val favTomb = LibraryMerge.maxDates(remote.map { it.favoriteTombstones })
        val histTomb = LibraryMerge.maxDates(remote.map { it.historyTombstones })
        val skipTomb = LibraryMerge.maxDates(remote.map { it.customSkipTombstones })
        val lengthTomb = LibraryMerge.maxDates(remote.map { it.introLengthTombstones })
        val remoteResets = remote.mapNotNull { it.resetAt }
        val remoteCleared = remote.mapNotNull { it.historyClearedAt }
        val remoteStatsResets = remoteStats.mapNotNull { it.resetAt }

        // Ein Zurücksetzen in der Zukunft ist für sich schon verdächtig.
        if ((remoteResets + remoteCleared + remoteStatsResets).any { it > limit }) add(SyncReason.FutureTimestamp)

        // Ein verlorener Eintrag ist „normal“, wenn sein eigener, neuerer Löschvermerk ihn erklärt.
        fun cause(tomb: Instant?, itemStamp: Instant): Cause = when {
            tomb == null || tomb <= itemStamp -> Cause.Other
            tomb > limit -> Cause.Future
            else -> Cause.Tombstone
        }
        var unexplainedReset = false
        var unexplainedHistory = false
        fun handle(c: Cause, history: Boolean = false) {
            when (c) {
                Cause.Tombstone -> Unit
                Cause.Future -> add(SyncReason.FutureTimestamp)
                Cause.Other -> if (history) unexplainedHistory = true else unexplainedReset = true
            }
        }

        val mergedFavorites = merged.favorites.map { it.id }.toSet()
        for (f in local.favorites) if (f.id !in mergedFavorites) handle(cause(favTomb[f.id], f.addedAt))
        val mergedHistory = merged.history.map { it.id }.toSet()
        for (h in local.history) if (h.id !in mergedHistory) handle(cause(histTomb[h.id], h.updatedAt), history = true)
        val mergedSkips = merged.customSkips.map { it.key }.toSet()
        for (s in local.customSkips) if (s.key !in mergedSkips) handle(cause(skipTomb[s.key], s.updatedAt))
        val mergedLengths = merged.introLengths.map { it.key }.toSet()
        for (l in local.introLengths) if (l.key !in mergedLengths) handle(cause(lengthTomb[l.key], l.updatedAt))
        // Fortschritt verschwindet nur durch ein Zurücksetzen (es gibt keine Löschvermerke pro Folge).
        if (losses.progressRemoved > 0) unexplainedReset = true

        if (unexplainedReset) add(if (remoteResets.isNotEmpty()) SyncReason.RemoteReset else SyncReason.Unexplained)
        if (unexplainedHistory) {
            add(
                when {
                    remoteCleared.isNotEmpty() -> SyncReason.HistoryCleared
                    remoteResets.isNotEmpty() -> SyncReason.RemoteReset
                    else -> SyncReason.Unexplained
                },
            )
        }
        if (losses.statsSessions > 0) add(SyncReason.StatsReset)

        if (losses.favorites >= FAVORITES_THRESHOLD) add(SyncReason.TooMany("Favoriten", losses.favorites))
        if (losses.history >= HISTORY_THRESHOLD) add(SyncReason.TooMany("Verlaufseinträge", losses.history))
        if (losses.customSkips >= CUSTOM_SKIPS_THRESHOLD) add(SyncReason.TooMany("eigene Intro-Zeiten", losses.customSkips))
        if (losses.statsSessions >= STATS_SESSIONS_THRESHOLD) add(SyncReason.TooMany("Statistik-Sitzungen", losses.statsSessions))
        val progressHits = losses.progressRemoved + losses.progressBackwards
        if (progressHits >= PROGRESS_THRESHOLD) add(SyncReason.TooMany("Folgen mit Fortschritt", progressHits))

        fun items(s: LibraryState) = s.favorites.size + s.history.size + s.customSkips.size + s.introLengths.size +
            s.progress.values.count { it.watched || it.position > 0 }
        if (items(local) >= WHOLESALE_MIN_ITEMS && items(merged) == 0) add(SyncReason.Wholesale)
        return out
    }

    /** „Ordner übernehmen“: allein der Stand der anderen Geräte. */
    fun adoptRemote(remote: List<SyncSnapshot>, localStats: StatsState, now: Instant = Instant.now()): Pair<LibraryState, StatsState> {
        val library = LibraryMerge.merge(remote.map { it.state }, now)
        // Die Statistik wird pro Gerät aufgezeichnet: die eigenen Sitzungen ersetzt nur ein Zurücksetzen.
        val stats = StatsMerge.merge(listOf(localStats) + remote.map { it.stats }, now)
        return library to stats
    }

    /** Neuester Zurücksetz-, Leer- oder Löschvermerk der Stände. */
    fun newestMarker(states: List<LibraryState>): Instant {
        var newest = DISTANT_PAST
        for (s in states) {
            val dates = listOfNotNull(s.resetAt, s.historyClearedAt) +
                s.favoriteTombstones.values + s.historyTombstones.values + s.customSkipTombstones.values + s.introLengthTombstones.values
            for (d in dates) if (d > newest) newest = d
        }
        return newest
    }

    /**
     * „Dieses Gerät behalten“: gibt [local] als maßgeblichen Stand zurück. Ausgedrückt wird das mit einem neuen
     * `resetAt`, das neuer als jeder Vermerk der anderen Geräte ist, und allen lokalen Einträgen kurz danach
     * (die Reihenfolge von Favoriten und Verlauf bleibt). Die anderen Geräte verwerfen dann alles Ältere.
     */
    fun assertLocal(local: LibraryState, over: List<LibraryState>, now: Instant = Instant.now()): LibraryState {
        val marker = maxOf(newestMarker(over), local.resetAt ?: DISTANT_PAST)
        val resetAt = maxOf(now, marker.plusMillis(500))
        val base = resetAt.plusSeconds(1)
        fun rankMap(dates: List<Instant>): Map<Instant, Instant> =
            dates.toSortedSet().withIndex().associate { (i, d) -> d to base.plusMillis(i.toLong()) }

        val favRanks = rankMap(local.favorites.map { it.addedAt })
        val histRanks = rankMap(local.history.map { it.updatedAt })
        return LibraryState(
            resetAt = resetAt,
            favorites = local.favorites.map { it.copy(addedAt = favRanks[it.addedAt] ?: base) },
            history = local.history.map { it.copy(updatedAt = histRanks[it.updatedAt] ?: base) },
            progress = local.progress.mapValues { it.value.copy(updatedAt = base) },
            languages = local.languages.mapValues { it.value.copy(updatedAt = base) },
            customSkips = local.customSkips.map { it.copy(updatedAt = base) },
            introLengths = local.introLengths.map { it.copy(updatedAt = base) },
        )
    }
}
