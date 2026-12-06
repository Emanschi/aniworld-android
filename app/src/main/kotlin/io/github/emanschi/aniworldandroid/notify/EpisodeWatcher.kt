package io.github.emanschi.aniworldandroid.notify

import android.content.Context
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.notify.EpisodeCheck
import io.github.emanschi.aniworldandroid.core.notify.EpisodeSnapshot
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Instant

/**
 * Prüft die Favoriten lokal auf neue Folgen, Staffeln und Filme und meldet sie per Mitteilung
 * (Gegenstück zu `EpisodeWatcher`). Auslöser: WorkManager im Hintergrund und der App-Start
 * (höchstens alle 30 Minuten).
 */
class EpisodeWatcher(
    context: Context,
    private val service: AniworldService,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "episode-watch.json")
    private val prefs = appContext.getSharedPreferences("notify", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()
    private val _lastCheckAt = MutableStateFlow(prefs.getLong(KEY_LAST_CHECK, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli))
    val lastCheckAt: StateFlow<Instant?> = _lastCheckAt.asStateFlow()

    /** Beim App-Start: prüft, wenn die letzte automatische Prüfung länger als 30 Minuten her ist. */
    suspend fun runIfDue() {
        if (!settings.current.notifyNewEpisodes) return
        val last = prefs.getLong(KEY_LAST_AUTO_RUN, 0)
        if (System.currentTimeMillis() - last < ACTIVE_INTERVAL_MILLIS) return
        runAuto()
    }

    /** Automatischer Lauf (Hintergrund oder App-Start). */
    suspend fun runAuto() {
        prefs.edit().putLong(KEY_LAST_AUTO_RUN, System.currentTimeMillis()).apply()
        if (settings.current.notifyNewEpisodes) checkNow()
    }

    /** Startet [checkNow], unabhängig vom aufrufenden Screen. */
    fun launchCheck() {
        scope.launch { checkNow() }
    }

    /** Prüft die Favoriten nacheinander, am längsten ungeprüfte zuerst. Gibt die Zahl neuer Folgen zurück. */
    suspend fun checkNow(): Int {
        if (mutex.isLocked) return 0
        return mutex.withLock {
            _isChecking.value = true
            try {
                check()
            } finally {
                _isChecking.value = false
                val now = Instant.now()
                _lastCheckAt.value = now
                prefs.edit().putLong(KEY_LAST_CHECK, now.toEpochMilli()).apply()
            }
        }
    }

    private suspend fun check(): Int {
        val favorites = library.state.value.favorites
        val slugs = favorites.map { it.series.slug }.toSet()
        val snapshots = load().filterKeys { it in slugs }.toMutableMap()
        val batch = favorites
            .sortedBy { snapshots[it.series.slug]?.checkedAt ?: Instant.EPOCH }
            .take(MAX_SERIES_PER_RUN)
        var total = 0
        try {
            for ((index, favorite) in batch.withIndex()) {
                if (index > 0) delay(400)
                val series = favorite.series
                val result = try {
                    val detail = service.seriesDetail(series.slug)
                    EpisodeCheck.check(snapshots[series.slug], detail.seasons.map { it.number }, Instant.now()) { season ->
                        service.episodes(series.slug, season)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: continue
                snapshots[series.slug] = result.snapshot
                if (result.newEpisodes.isNotEmpty()) {
                    total += result.newEpisodes.size
                    notify(series, result.newEpisodes)
                }
            }
        } finally {
            save(snapshots)
        }
        return total
    }

    private fun notify(series: SeriesSummary, episodes: List<EpisodeRef>) {
        val (title, body) = if (episodes.size == 1) {
            val e = episodes.first()
            val name = if (e.title.isEmpty()) e.code else "${e.code} – ${e.title}"
            "Neue Folge: ${series.title}" to "$name ist jetzt verfügbar"
        } else {
            "Neue Folgen: ${series.title}" to "${episodes.size} neue Folgen sind jetzt verfügbar"
        }
        Notifier.post(appContext, Notifier.CHANNEL_EPISODES, "new-episodes-${series.slug}", title, body, series)
    }

    private fun load(): Map<String, EpisodeSnapshot> =
        runCatching { EpisodeCheck.decode(file.readText()) }.getOrDefault(emptyMap())

    private fun save(entries: Map<String, EpisodeSnapshot>) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(EpisodeCheck.encode(entries))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    private companion object {
        const val MAX_SERIES_PER_RUN = 30
        const val ACTIVE_INTERVAL_MILLIS = 30 * 60 * 1000L
        const val KEY_LAST_CHECK = "episodeWatcher.lastCheckAt"
        const val KEY_LAST_AUTO_RUN = "episodeWatcher.lastAutoRunAt"
    }
}
