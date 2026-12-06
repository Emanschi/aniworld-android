package io.github.emanschi.aniworldandroid.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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

    private var records: List<DownloadRecord> = load()
    private val downloads = mutableMapOf<String, Download>()
    private val failures = mutableMapOf<String, String>()
    private var resolvingId: String? = null
    private var resolveJob: Job? = null
    private var progressJob: Job? = null
    @Volatile private var unmetered = true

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
                // Downloads ohne Eintrag (z. B. nach einem Absturz) entfernen.
                downloads.keys.filter { id -> records.none { it.id == id } }.forEach { downloadManager.removeDownload(it) }
                downloads.values.firstOrNull { !it.isTerminalState }?.let { activeHeaders = DownloadsJson.decodeHeaders(it.request.data) }
                refresh()
                pump()
            }

            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                downloads[download.request.id] = download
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
        watchNetwork()
        scope.launch {
            settings.state.map { it.downloadOnlyOnWiFi }.distinctUntilChanged().collect { wifiOnly ->
                manager.requirements = Requirements(if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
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

    /** Für die Wiedergabe aus den Downloads: alle fertigen Folgen derselben Staffel. */
    fun completedEpisodes(slug: String, season: Int): List<EpisodeRef> =
        records.filter { it.series.slug == slug && it.episode.season == season && completedRequest(it.id) != null }
            .map { it.episode }.sortedBy { it.number }

    // ---- Aktionen ----

    fun download(series: SeriesSummary, episodes: List<EpisodeRef>, language: StreamLanguage?) {
        val added = Downloads.adding(records, series, episodes, language, Instant.now())
        if (added.isEmpty()) return
        records = records + added
        save()
        refresh()
        pump()
    }

    fun retry(episodeId: String) {
        failures.remove(episodeId)
        if (downloads[episodeId]?.state == Download.STATE_FAILED) manager.removeDownload(episodeId) // pump() folgt in onDownloadRemoved
        refresh()
        pump()
    }

    fun delete(episodeIds: Collection<String>) {
        val ids = episodeIds.toSet()
        if (ids.isEmpty()) return
        if (resolvingId in ids) {
            resolveJob?.cancel()
            resolvingId = null
        }
        records = records.filterNot { it.id in ids }
        ids.forEach { id ->
            failures.remove(id)
            if (downloads.containsKey(id)) manager.removeDownload(id)
        }
        save()
        refresh()
        pump()
    }

    fun delete(episodeId: String) = delete(listOf(episodeId))

    fun deleteAll() = delete(records.map { it.id })

    /** „Gesehene Folgen automatisch löschen“: nach dem Schließen des Players. */
    fun deleteIfWatched(episode: EpisodeRef) {
        if (!settings.current.autoDeleteWatchedDownloads) return
        if (completedRequest(episode.id) == null) return
        if (library.current.progress(episode)?.watched == true) delete(episode.id)
    }

    // ---- Ablauf ----

    private fun pump() {
        if (resolveJob?.isActive == true) return
        if (downloads.values.any { !it.isTerminalState && it.state != Download.STATE_REMOVING }) return
        if (settings.current.downloadOnlyOnWiFi && !unmetered) return
        val next = records.firstOrNull { it.id !in downloads && it.id !in failures } ?: return
        resolveJob = scope.launch { resolveAndStart(next) }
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
            val stream = service.resolveStream(hosters, chosen, prefs, s.verifyStreams, emptySet())
            activeHeaders = stream.headers
            val item = MediaItem.Builder()
                .setUri(stream.url)
                .apply { if (stream.url.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .build()
            val request = buildRequest(record.id, item, DownloadsJson.encodeHeaders(stream.headers))
            if (records.none { it.id == record.id }) return // inzwischen gelöscht
            manager.addDownload(request)
            runCatching { DownloadService.start(appContext, AniworldDownloadService::class.java) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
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
        val wifiHold = settings.current.downloadOnlyOnWiFi && !unmetered
        _items.value = records.map { record ->
            val d = downloads[record.id]
            val phase = when {
                record.id == resolvingId -> DownloadPhase.Resolving
                failures[record.id] != null -> DownloadPhase.Failed(failures.getValue(record.id))
                d == null -> if (wifiHold) DownloadPhase.WaitingForWifi else DownloadPhase.Queued
                d.state == Download.STATE_COMPLETED -> DownloadPhase.Completed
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

    private fun watchNetwork() {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        unmetered = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ?: false
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                    update(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))

                override fun onLost(network: Network) = update(false)

                private fun update(value: Boolean) {
                    if (unmetered == value) return
                    unmetered = value
                    scope.launch { refresh(); pump() }
                }
            })
        }
    }

    private fun load(): List<DownloadRecord> =
        runCatching { if (file.exists()) DownloadsJson.decode(file.readText()) else emptyList() }.getOrDefault(emptyList())

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(DownloadsJson.encode(records))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }
}
