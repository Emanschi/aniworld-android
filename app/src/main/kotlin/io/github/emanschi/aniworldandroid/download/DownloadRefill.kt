package io.github.emanschi.aniworldandroid.download

import io.github.emanschi.aniworldandroid.core.download.RefillEntry
import io.github.emanschi.aniworldandroid.core.download.RefillState
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.download.WatchedDownloads
import io.github.emanschi.aniworldandroid.core.json.SafeFile
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.RefillMode
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * „Automatisch nachladen“: hält von ausgewählten Serien die nächsten ungesehenen Folgen bereit. Gesehene werden
 * gelöscht, die nächste kommt im WLAN dazu. Der Stand gilt nur für dieses Gerät.
 */
class DownloadRefill(
    private val file: File,
    private val service: AniworldService,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val downloads: DownloadRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(SafeFile.load(file, counts = { emptyMap() }, decode = RefillState::decode).value ?: RefillState())
    val state: StateFlow<RefillState> = _state.asStateFlow()
    private val running = mutableSetOf<String>()
    private val again = mutableSetOf<String>()
    private var lastFullRun: Instant = Instant.EPOCH

    fun isActive(slug: String): Boolean = settings.current.refillMode != RefillMode.Off && slug in _state.value.series

    /** @param start erste Folge, die bereitliegen soll. */
    fun activate(series: SeriesSummary, start: EpisodeRef) {
        change { it.copy(series = it.series + (series.slug to RefillEntry(series, start.season, start.number, Instant.now()))) }
        refill(series.slug)
    }

    fun deactivate(slug: String) {
        if (slug !in _state.value.series) return
        change { s -> s.copy(series = s.series - slug, skipped = s.skipped.filterTo(HashSet()) { WatchedDownloads.slugOf(it) != slug }) }
    }

    fun deactivateAll() = change { RefillState() }

    /** Von Hand gestartete Downloads. Bei „Immer“ schaltet das auch das Nachladen ein. */
    fun userStarted(series: SeriesSummary, episodes: List<EpisodeRef>) {
        val ids = episodes.mapTo(HashSet()) { it.id }
        if (_state.value.skipped.any { it in ids }) change { it.copy(skipped = it.skipped - ids) }
        if (settings.current.refillMode != RefillMode.Always || series.slug in _state.value.series) return
        val first = episodes.filter { it.season > 0 }.minWithOrNull(compareBy({ it.season }, { it.number })) ?: return
        activate(series, first)
    }

    /** Ein Download wurde entfernt. Ungesehen heißt absichtlich, also kommt er nicht von selbst wieder. */
    fun removed(id: String) {
        val slug = WatchedDownloads.slugOf(id) ?: return
        if (slug !in _state.value.series || library.current.progress[id]?.watched == true || id in _state.value.skipped) return
        change { it.copy(skipped = it.skipped + id) }
    }

    /** Alle Serien, z. B. um neu erschienene Folgen zu holen; höchstens alle 30 Minuten. */
    fun refillAllIfDue() {
        val now = Instant.now()
        if (settings.current.refillMode == RefillMode.Off || Duration.between(lastFullRun, now) < Duration.ofMinutes(30)) return
        lastFullRun = now
        _state.value.series.keys.forEach(::refill)
    }

    fun refill(slug: String) {
        if (!isActive(slug)) return
        if (!running.add(slug)) {
            again += slug
            return
        }
        scope.launch {
            try {
                run(slug)
            } finally {
                running -= slug
            }
            if (again.remove(slug)) refill(slug)
        }
    }

    private suspend fun run(slug: String) {
        val entry = _state.value.series[slug] ?: return
        downloads.removeWatched(slug = slug)
        val last = library.current.lastWatched(slug)?.takeIf { it.updatedAt > entry.since && it.episode.season > 0 }
        val season = last?.episode?.season ?: entry.season
        val number = last?.episode?.number ?: entry.number
        val count = settings.current.refillCount
        fun targets(episodes: List<EpisodeRef>) =
            WatchedDownloads.refillTargets(episodes, season, number, count, library.current.progress, _state.value.skipped)

        // Ohne Verbindung passiert nichts; das nächste Ereignis oder der nächste Start versucht es wieder.
        var episodes = attempt { service.episodes(slug, season) } ?: return
        if (targets(episodes).size < count) {
            val later = attempt { service.seriesDetail(slug) }?.seasons.orEmpty().map { it.number }.filter { it > season }.sorted()
            for (n in later) {
                episodes = episodes + (attempt { service.episodes(slug, n) } ?: break)
                if (targets(episodes).size >= count) break
            }
        }
        // Während des Ladens ausgeschaltet oder alles gelöscht.
        if (!isActive(slug)) return
        // Gescheiterte bleiben dem User überlassen, sonst würde es ewig weiter versucht.
        val missing = targets(episodes).filter { downloads.item(it.id) == null }
        if (missing.isEmpty()) return
        downloads.download(entry.series, missing, library.preferredLanguage(slug), automatic = true)
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun change(transform: (RefillState) -> RefillState) {
        _state.update(transform)
        runCatching { SafeFile.write(file, _state.value.encode()) }
    }
}
