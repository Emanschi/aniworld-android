package io.github.emanschi.aniworldandroid.download

import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import io.github.emanschi.aniworldandroid.core.download.WatchedDownloads
import io.github.emanschi.aniworldandroid.core.json.SafeFile
import io.github.emanschi.aniworldandroid.data.NetworkStatus
import io.github.emanschi.aniworldandroid.ui.Format
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.download.DownloadRecord
import io.github.emanschi.aniworldandroid.core.download.Downloads
import io.github.emanschi.aniworldandroid.core.download.DownloadsJson
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import io.github.emanschi.aniworldandroid.ui.components.ErrorInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Zustand einer Folge in den Downloads. */
sealed interface DownloadPhase {
    data object Queued : DownloadPhase
    data object WaitingForWifi : DownloadPhase
    data object Resolving : DownloadPhase
    data class Downloading(val progress: Float?) : DownloadPhase
    data object Completed : DownloadPhase
    data class Failed(val message: String) : DownloadPhase
}

data class DownloadItem(val record: DownloadRecord, val phase: DownloadPhase, val bytes: Long) {
    val id: String get() = record.id
    val isCompleted: Boolean get() = phase == DownloadPhase.Completed
    val isActive: Boolean get() = phase !is DownloadPhase.Completed && phase !is DownloadPhase.Failed
}

/**
 * Offline-Downloads (Gegenstück zu `DownloadManager` unter iOS). Eigene Warteschlange in `downloads.json`;
 * jede Folge wird erst kurz vor dem Laden aufgelöst (Links der Hoster laufen ab) und dann an den
 * Media3-`DownloadManager` übergeben, der nacheinander in einen eigenen Cache lädt.
 */
@OptIn(UnstableApi::class)
class DownloadRepository(
    context: Context,
    private val service: AniworldService,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val network: NetworkStatus,
    private val covers: OfflineCovers,
    private val log: EventLog,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val file = File(appContext.filesDir, "downloads.json")
    private val databaseProvider = StandaloneDatabaseProvider(appContext)
    private val cache = SimpleCache(File(appContext.filesDir, "downloads"), NoOpCacheEvictor(), databaseProvider)

    /** Header des gerade ladenden Streams (es läuft immer nur ein Download gleichzeitig). */
    @Volatile private var activeHeaders: Map<String, String> = emptyMap()

    private val httpFactory = DataSource.Factory {
        val headers = activeHeaders
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
            .apply { headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { setUserAgent(it.value) } }
            .createDataSource()
    }

    val manager = DownloadManager(appContext, databaseProvider, cache, httpFactory, Executors.newFixedThreadPool(2)).apply {
        maxParallelDownloads = 1
        minRetryCount = 3
    }

    /** Liest fertige Downloads nur aus dem Cache. */
    val offlineDataSourceFactory: DataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(null)
        .setCacheWriteDataSinkFactory(null)

    private var records: List<DownloadRecord> =
        SafeFile.load(file, counts = { mapOf("" to it.size) }, decode = DownloadsJson::decode).value.orEmpty()
    private val downloads = mutableMapOf<String, Download>()
    /** Erst wenn der Bestand eingelesen ist, steht fest, was noch fehlt. Vorher würde Fertiges noch einmal geladen. */
    private var isLoaded = false
    private val failures = mutableMapOf<String, String>()
    private var resolvingId: String? = null
    private var resolveJob: Job? = null
    private var progressJob: Job? = null
    private val unmetered get() = network.current.let { it.isOnline && !it.isMetered }

    /** Hoster, mit denen eine Folge schon gescheitert ist, und der gerade benutzte. */
    private val triedHosters = mutableMapOf<String, Set<String>>()
    private val currentHoster = mutableMapOf<String, String>()

    /** Vom Player geöffnete Folge; ihre Datei wird nie gelöscht, solange sie läuft. */
    private var playingId: String? = null
    private val deleteAfterPlayback = mutableSetOf<String>()

    /** „Automatisch nachladen“. */
    val refill = DownloadRefill(File(appContext.filesDir, "download-refill.json"), service, settings, library, this)

    private val _notice = MutableStateFlow<String?>(null)
    /** Kurze Meldung für den Nutzer (zu wenig Platz …). */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()
    private val _usedBytes = MutableStateFlow(0L)
    val usedBytes: StateFlow<Long> = _usedBytes.asStateFlow()

    init {
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) {
                runCatching {
                    downloadManager.downloadIndex.getDownloads().use { cursor ->
                        while (cursor.moveToNext()) downloads[cursor.download.request.id] = cursor.download
                    }
                }
                isLoaded = true
                // Downloads ohne Eintrag (z. B. nach einem Absturz) entfernen.
                downloads.keys.filter { id -> records.none { it.id == id } }.forEach { downloadManager.removeDownload(it) }
                downloads.values.firstOrNull { !it.isTerminalState }?.let { activeHeaders = DownloadsJson.decodeHeaders(it.request.data) }
                removeWatched()
                applyRequirements() // die Bedingung „nur im WLAN“ einer unterbrochenen Folge gilt weiter
                refresh()
                pump()
                resumeInterrupted()
                saveCovers()
            }

            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                val id = download.request.id
                val before = downloads.put(id, download)?.state
                if (download.state != before) {
                    if (download.state == Download.STATE_COMPLETED) {
                        log.add(LogStep.DownloadDone)
                        triedHosters.remove(id)
                    } else if (download.state == Download.STATE_FAILED) {
                        log.addError(LogStep.DownloadFailed, finalException, currentHoster[id])
                        if (tryNextHoster(id)) return
                    }
                }
                if (download.state == Download.STATE_DOWNLOADING) activeHeaders = DownloadsJson.decodeHeaders(download.request.data)
                refresh()
                if (download.isTerminalState) pump()
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                downloads.remove(download.request.id)
                refresh()
                pump()
            }

            override fun onWaitingForRequirementsChanged(downloadManager: DownloadManager, waitingForRequirements: Boolean) = refresh()
        })
        scope.launch {
            network.state.map { it.isOnline to it.isMetered }.distinctUntilChanged().collect { (online, _) ->
                refresh()
                pump()
                if (online) saveCovers()
            }
        }
        library.onWatched = { slug -> refill.refill(slug) }
        library.onRemoteWatched = { ids ->
            removeWatched(ids)
            ids.mapNotNullTo(HashSet(), WatchedDownloads::slugOf).forEach(refill::refill)
        }
        scope.launch {
            settings.state.map { it.downloadOnlyOnWiFi }.distinctUntilChanged().collect { wifiOnly ->
                applyRequirements(wifiOnly)
                refresh()
                pump()
            }
        }
    }

    // ---- Abfragen ----

    fun item(episodeId: String): DownloadItem? = _items.value.firstOrNull { it.id == episodeId }

    /** Die Anfrage eines fertigen Downloads, um ihn offline abzuspielen. */
    fun completedRequest(episodeId: String): DownloadRequest? =
        downloads[episodeId]?.takeIf { it.state == Download.STATE_COMPLETED }?.request

    /** Für den Cast-Proxy: ob eine URL (Datei, Playlist oder Segment) im Download-Speicher liegt. */
    fun isCached(url: String): Boolean = runCatching { url in cache.keys }.getOrDefault(false)

    /** Für den Cast-Proxy: Gesamtgröße einer gespeicherten URL, falls bekannt. */
    fun cachedLength(url: String): Long? = runCatching {
        ContentMetadata.getContentLength(cache.getContentMetadata(url)).takeIf { it >= 0 }
    }.getOrNull()

    /** Für den Cast-Proxy: liest einen Teil einer gespeicherten URL nur aus dem Cache. */
    fun cachedDataSource(): DataSource = offlineDataSourceFactory.createDataSource()

    fun completedRecord(episodeId: String): DownloadRecord? =
        records.firstOrNull { it.id == episodeId }?.takeIf { completedRequest(episodeId) != null }

    /** Für die Wiedergabe aus den Downloads: alle fertigen Folgen einer Staffel bzw. Serie. */
    fun completedEpisodes(slug: String, season: Int? = null): List<EpisodeRef> =
        records.filter { it.series.slug == slug && (season == null || it.episode.season == season) && completedRequest(it.id) != null }
            .map { it.episode }.sortedWith(compareBy({ it.season }, { it.number }))

    // ---- Aktionen ----

    /** Fertige Downloads, auf Wunsch nur einer Serie/Staffel bzw. nur gesehene. */
    fun finished(slug: String? = null, season: Int? = null, watchedOnly: Boolean = false): List<DownloadRecord> {
        val progress = library.current.progress
        return records.filter {
            (slug == null || it.series.slug == slug) && (season == null || it.episode.season == season) &&
                completedRequest(it.id) != null && (!watchedOnly || progress[it.id]?.watched == true)
        }
    }

    fun bytes(records: List<DownloadRecord>): Long = records.sumOf { downloads[it.id]?.bytesDownloaded ?: 0L }

    /** @param automatic vom Nachladen gestartet: nur im WLAN und ohne das Nachladen selbst einzuschalten. */
    fun download(series: SeriesSummary, episodes: List<EpisodeRef>, language: StreamLanguage?, automatic: Boolean = false, onlyOnWifi: Boolean = automatic) {
        if (!automatic) refill.userStarted(series, episodes)
        // Von Hand angefordert: Es gelten wieder die eigenen Einstellungen, und Gescheitertes darf noch einmal.
        val wanted = if (onlyOnWifi) emptySet() else episodes.mapTo(HashSet()) { it.id }
        val known = records.map { if (it.onlyOnWifi && it.id in wanted) it.copy(onlyOnWifi = false) else it }
        val added = Downloads.adding(known, series, episodes, language, Instant.now(), onlyOnWifi)
        if (added.isEmpty() && known == records) return
        records = known + added
        applyRequirements()
        save()
        scope.launch { covers.save(series) }
        refresh()
        pump()
    }

    /** Setzt eine Folge fort, die beim Beenden der App gerade lud. Aus dem Hintergrund verbietet Android das; dann klappt es beim Öffnen. */
    fun resumeInterrupted() {
        if (downloads.values.none { !it.isTerminalState && it.state != Download.STATE_REMOVING }) return
        runCatching { DownloadService.start(appContext, AniworldDownloadService::class.java) }
    }

    fun retry(episodeId: String) {
        failures.remove(episodeId)
        triedHosters.remove(episodeId)
        if (downloads[episodeId]?.state == Download.STATE_FAILED) manager.removeDownload(episodeId) // pump() folgt in onDownloadRemoved
        refresh()
        pump()
    }

    /** Beim nächsten Versuch einen anderen Hoster nehmen; false, wenn es genug Versuche waren. */
    private fun tryNextHoster(id: String): Boolean {
        val hoster = currentHoster[id] ?: return false
        val tried = triedHosters[id].orEmpty() + hoster
        if (tried.size >= MAX_HOSTERS || records.none { it.id == id }) return false
        triedHosters[id] = tried
        manager.removeDownload(id) // pump() folgt in onDownloadRemoved
        return true
    }

    /** Löscht bzw. bricht ab. Die gerade laufende Folge kommt erst nach dem Schließen des Players dran. */
    fun delete(episodeIds: Collection<String>) {
        val ids = episodeIds.toMutableSet()
        playingId?.let { playing ->
            if (completedRequest(playing) != null && ids.remove(playing)) {
                deleteAfterPlayback += playing
                _notice.value = "Die Folge läuft gerade. Der Download wird gelöscht, sobald du sie beendest."
            }
        }
        if (ids.isEmpty()) return
        ids.forEach(refill::removed)
        if (resolvingId in ids) {
            resolveJob?.cancel()
            resolvingId = null
        }
        records = records.filterNot { it.id in ids }
        ids.forEach { id ->
            failures.remove(id)
            triedHosters.remove(id)
            currentHoster.remove(id)
            if (downloads.containsKey(id)) manager.removeDownload(id)
        }
        covers.keepOnly(records.mapTo(HashSet()) { it.series.slug })
        save()
        refresh()
        pump()
    }

    fun delete(episodeId: String) = delete(listOf(episodeId))

    /** Alles löschen beendet auch das Nachladen, sonst kämen die Folgen gleich wieder. */
    fun deleteAll() {
        refill.deactivateAll()
        delete(records.map { it.id })
    }

    /** Alle Downloads einer Serie bzw. Staffel, auch wartende; beendet das Nachladen der Serie. */
    fun deleteSeries(slug: String, season: Int? = null) {
        if (season != 0) refill.deactivate(slug)
        delete(records.filter { it.series.slug == slug && (season == null || it.episode.season == season) }.map { it.id })
    }

    /** „Gesehene löschen“ von Hand. Wartende bleiben, die wurden absichtlich gestartet. */
    fun deleteWatched(slug: String? = null, season: Int? = null) = delete(finished(slug, season, watchedOnly = true).map { it.id })

    fun clearNotice() { _notice.value = null }

    /** Vom Player: welche Folge offen ist (null = keine). Löscht, was darauf warten musste. */
    fun setPlaying(id: String?) {
        if (playingId == id) return
        val previous = playingId
        playingId = id
        val ready = deleteAfterPlayback.filter { it != id }
        deleteAfterPlayback -= ready.toSet()
        delete(ready)
        previous?.let(WatchedDownloads::slugOf)?.let(refill::refill)
    }

    /** Ob gesehene Folgen dieser Serie von selbst gelöscht werden. */
    fun deletesWatched(slug: String): Boolean = settings.current.autoDeleteWatchedDownloads || refill.isActive(slug)

    /** Der Player hat eine in dieser Sitzung zu Ende geschaute Folge verlassen. */
    fun leftWatched(series: SeriesSummary, episode: EpisodeRef) {
        if (completedRequest(episode.id) != null && deletesWatched(series.slug)) delete(episode.id)
    }

    /**
     * Gesehene Folgen automatisch löschen, auch wenn sie auf einem anderen Gerät geschaut wurden. [only] beschränkt
     * auf gerade abgeglichene Folgen, [slug] auf eine Serie.
     */
    fun removeWatched(only: Set<String>? = null, slug: String? = null) {
        val candidates = records.filter {
            (only == null || it.id in only) && (slug == null || it.series.slug == slug) && deletesWatched(it.series.slug)
        }.map { WatchedDownloads.Item(it.id, it.addedAt) }
        delete(WatchedDownloads.removable(candidates, library.current.progress, playingId))
    }

    private fun saveCovers() {
        val series = records.map { it.series }.distinctBy { it.slug }
        scope.launch { series.forEach { covers.save(it) } }
    }

    // ---- Ablauf ----

    private fun pump() {
        if (!isLoaded || resolveJob?.isActive == true) return
        if (downloads.values.any { !it.isTerminalState && it.state != Download.STATE_REMOVING }) return
        if (!network.current.isOnline) return
        val queued = records.filter { it.id !in downloads && it.id !in failures }
        val next = queued.firstOrNull { unmetered || !wifiOnly(it) } ?: return
        val free = appContext.filesDir.usableSpace
        if (free in 1..<MIN_FREE_BYTES) {
            queued.forEach { failures[it.id] = "Zu wenig Speicherplatz" }
            _notice.value = "Auf dem Gerät sind nur noch ${Format.bytes(free)} frei. Schaffe Platz und starte die Downloads dann erneut."
            refresh()
            return
        }
        resolveJob = scope.launch { resolveAndStart(next) }
    }

    private fun wifiOnly(record: DownloadRecord) = settings.current.downloadOnlyOnWiFi || record.onlyOnWifi

    /** Es läuft immer nur ein Download, also gelten die Bedingungen für ihn. */
    private fun applyRequirements(wifiOnlySetting: Boolean = settings.current.downloadOnlyOnWiFi, record: DownloadRecord? = null) {
        val active = record ?: records.firstOrNull { downloads[it.id]?.isTerminalState == false }
        val wifi = wifiOnlySetting || active?.onlyOnWifi == true
        manager.requirements = Requirements(if (wifi) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
    }

    private suspend fun resolveAndStart(record: DownloadRecord) {
        resolvingId = record.id
        refresh()
        try {
            val hosters = service.hosters(record.episode)
            if (hosters.isEmpty()) throw AniworldException.NoPlayableStream()
            val s = settings.current
            val prefs = s.streamPreferences
            val languages = service.availableLanguages(hosters, prefs)
            val chosen = record.language?.takeIf { it in languages } ?: languages.firstOrNull()
            val stream = service.resolveStream(hosters, chosen, prefs, s.verifyStreams, triedHosters[record.id].orEmpty())
            currentHoster[record.id] = stream.hoster
            log.add(LogStep.DownloadStarted, stream.hoster)
            activeHeaders = stream.headers
            val item = MediaItem.Builder()
                .setUri(stream.url)
                .apply { if (stream.url.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .build()
            val request = buildRequest(record.id, item, DownloadsJson.encodeHeaders(stream.headers))
            if (records.none { it.id == record.id }) return // inzwischen gelöscht
            applyRequirements(record = record)
            manager.addDownload(request)
            runCatching { DownloadService.start(appContext, AniworldDownloadService::class.java) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.addError(LogStep.DownloadFailed, e)
            if (records.any { it.id == record.id }) {
                failures[record.id] = ErrorInfo.of(e).let { "${it.title}: ${it.message}" }
            }
        } finally {
            if (resolvingId == record.id) resolvingId = null
            refresh()
        }
        if (failures.containsKey(record.id)) pump()
    }

    /** Wählt bei HLS die passende Qualität aus und erstellt die Anfrage. */
    private suspend fun buildRequest(id: String, item: MediaItem, data: ByteArray): DownloadRequest {
        val helper = DownloadHelper.forMediaItem(appContext, item, DefaultRenderersFactory(appContext), httpFactory)
        try {
            suspendCancellableCoroutine { cont ->
                helper.prepare(object : DownloadHelper.Callback {
                    override fun onPrepared(helper: DownloadHelper, tracksInfoAvailable: Boolean) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                })
            }
            return helper.getDownloadRequest(id, data)
        } finally {
            helper.release()
        }
    }

    private fun refresh() {
        val waiting = manager.isWaitingForRequirements
        _items.value = records.map { record ->
            val d = downloads[record.id]
            val phase = when {
                record.id == resolvingId -> DownloadPhase.Resolving
                failures[record.id] != null -> DownloadPhase.Failed(failures.getValue(record.id))
                d == null -> if (!unmetered && (wifiOnly(record) || !network.current.isOnline)) DownloadPhase.WaitingForWifi else DownloadPhase.Queued
                d.state == Download.STATE_COMPLETED -> DownloadPhase.Completed
                d.state == Download.STATE_FAILED && record.id in triedHosters && triedHosters.getValue(record.id).contains(currentHoster[record.id]) -> DownloadPhase.Queued
                d.state == Download.STATE_FAILED -> DownloadPhase.Failed("Download fehlgeschlagen")
                waiting -> DownloadPhase.WaitingForWifi
                d.state == Download.STATE_DOWNLOADING ->
                    DownloadPhase.Downloading(d.percentDownloaded.takeIf { it >= 0 }?.let { it / 100f })
                else -> DownloadPhase.Queued
            }
            DownloadItem(record, phase, d?.bytesDownloaded ?: 0)
        }
        _usedBytes.value = runCatching { cache.cacheSpace }.getOrDefault(0)
        val anyDownloading = downloads.values.any { it.state == Download.STATE_DOWNLOADING }
        if (anyDownloading && progressJob?.isActive != true) {
            progressJob = scope.launch {
                while (true) {
                    delay(1_000)
                    manager.currentDownloads.forEach { downloads[it.request.id] = it }
                    refresh()
                }
            }
        } else if (!anyDownloading) {
            progressJob?.cancel()
            progressJob = null
        }
    }

    private fun save() {
        runCatching { SafeFile.write(file, DownloadsJson.encode(records)) }
    }

    private companion object {
        const val MAX_HOSTERS = 3

        /** Darunter startet kein neuer Download. */
        const val MIN_FREE_BYTES = 500_000_000L
    }
}
