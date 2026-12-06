package io.github.emanschi.aniworldandroid.data

import android.content.SharedPreferences
import io.github.emanschi.aniworldandroid.core.SeriesDetail
import io.github.emanschi.aniworldandroid.core.stats.SeriesMeta
import io.github.emanschi.aniworldandroid.core.stats.StatsJson
import io.github.emanschi.aniworldandroid.core.stats.StatsMerge
import io.github.emanschi.aniworldandroid.core.stats.StatsInterval
import io.github.emanschi.aniworldandroid.core.stats.StatsPeriod
import io.github.emanschi.aniworldandroid.core.stats.StatsState
import io.github.emanschi.aniworldandroid.core.stats.WatchSession
import io.github.emanschi.aniworldandroid.core.stats.WatchStats
import io.github.emanschi.aniworldandroid.core.stats.WatchStatsCalculator
import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Sehstatistik in `stats.json` (Gegenstück zu `WatchStatsStore`, gleiches Format wie unter iOS). Hält die
 * letzten 24 Monate.
 */
class StatsRepository(private val file: File, private val prefs: SharedPreferences) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var state: StatsState = load()
    private var saveJob: Job? = null

    /** Zählt bei jeder Änderung hoch, damit Ansichten neu rechnen. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Kennung dieses Geräts (für das spätere Zusammenführen mehrerer Geräte). */
    val deviceId: String = prefs.getString(KEY_DEVICE, null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString(KEY_DEVICE, it).apply()
    }

    val sessions: List<WatchSession> get() = synchronized(lock) { state.sessions }
    val firstSessionDate: Instant? get() = sessions.minOfOrNull { it.startedAt }

    /** Speichert eine Sitzung; eine mit derselben id wird ersetzt. */
    fun record(session: WatchSession) {
        if (session.watchedSeconds < 30) return
        synchronized(lock) {
            state = state.copy(sessions = state.sessions.filterNot { it.id == session.id } + session)
        }
        changed()
    }

    fun hasSeriesMeta(slug: String): Boolean = synchronized(lock) { state.seriesMeta.containsKey(slug) }

    /** Genres und Altersfreigabe einer Serie für die Genre-Statistik. */
    fun noteSeries(detail: SeriesDetail) {
        if (detail.genres.isEmpty()) return
        val slug = detail.summary.slug
        synchronized(lock) {
            val old = state.seriesMeta[slug]
            if (old != null && old.genres == detail.genres && old.ageRating == detail.ageRating) return
            state = state.copy(seriesMeta = state.seriesMeta + (slug to SeriesMeta(detail.genres, detail.ageRating, Instant.now())))
        }
        changed(bump = false)
    }

    fun reset() {
        synchronized(lock) { state = StatsState(resetAt = Instant.now()) }
        changed()
    }

    fun stats(period: StatsPeriod, zone: ZoneId = ZoneId.systemDefault()): WatchStats {
        val s = synchronized(lock) { state }
        return WatchStatsCalculator(
            sessions = s.sessions,
            interval = period.interval(zone),
            zone = zone,
            seriesMeta = s.seriesMeta,
            previousInterval = period.previousInterval(zone),
            dataUsage = s.dataUsage,
        ).compute()
    }

    /** Statistik eines freien Zeitraums (z. B. die laufende Woche für das Widget). */
    fun stats(interval: StatsInterval, zone: ZoneId = ZoneId.systemDefault()): WatchStats {
        val s = synchronized(lock) { state }
        return WatchStatsCalculator(sessions = s.sessions, interval = interval, zone = zone, seriesMeta = s.seriesMeta).compute()
    }

    // Abgleich (Ordner-Sync)

    /** Zählt bei jeder lokalen Änderung hoch (nicht bei [apply]). */
    @Volatile
    var localRevision = 0
        private set

    /** Wird nach jeder lokalen Änderung aufgerufen (auf beliebigem Thread), nicht nach [apply]. */
    @Volatile
    var onChange: (() -> Unit)? = null

    fun exportState(): StatsState = synchronized(lock) { state }

    /** Was dieses Gerät in seine Sync-Datei schreibt: nur hier aufgezeichnete Sitzungen. */
    fun exportOwnState(): StatsState = synchronized(lock) {
        state.copy(sessions = state.sessions.filter { it.deviceId == deviceId }, dataUsage = state.dataUsage.filter { it.deviceId == deviceId })
    }

    /** Übernimmt einen zusammengeführten Stand; `restoredAt` gehört nur diesem Gerät. */
    fun apply(merged: StatsState) {
        val changed = synchronized(lock) {
            val next = merged.copy(restoredAt = state.restoredAt)
            if (next == state) false else { state = next; true }
        }
        if (changed) changed(local = false)
    }

    /** „Dieses Gerät behalten“ / Sicherung wiederherstellen: behält (oder setzt) die Statistik und markiert sie. */
    fun assertLocal(restoring: StatsState? = null, floor: Instant?) {
        synchronized(lock) {
            val base = restoring ?: state
            val newest = listOfNotNull(Instant.now(), floor, base.resetAt).max()
            state = base.copy(restoredAt = newest.plusSeconds(1))
        }
        changed()
        flush()
    }

    fun streak(now: Instant = Instant.now()): WatchStreak = WatchStreak.compute(sessions, now)

    /** Schreibt sofort (z. B. beim Schließen des Players). */
    fun flush() {
        saveJob?.cancel()
        write()
    }

    private fun changed(bump: Boolean = true, local: Boolean = true) {
        if (bump) _version.value += 1
        if (local) {
            localRevision += 1
            onChange?.invoke()
        }
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1_000)
            write()
        }
    }

    private fun write() {
        val text = synchronized(lock) {
            state = StatsMerge.merge(listOf(state))
            StatsJson.encodeState(state)
        }
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private fun load(): StatsState =
        runCatching { if (file.exists()) StatsJson.decodeState(file.readText()) else null }.getOrNull() ?: StatsState()

    private companion object {
        const val KEY_DEVICE = "sync.deviceID"
    }
}
