package io.github.emanschi.aniworldandroid

import io.github.emanschi.aniworldandroid.update.AnnouncementCenter
import android.content.Context
import io.github.emanschi.aniworldandroid.core.AniworldClient
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import io.github.emanschi.aniworldandroid.core.http.HttpClient
import io.github.emanschi.aniworldandroid.core.http.OkHttpTransport
import io.github.emanschi.aniworldandroid.data.AuthStore
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.NetworkStatus
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import io.github.emanschi.aniworldandroid.data.StatsRepository
import io.github.emanschi.aniworldandroid.download.DownloadRepository
import io.github.emanschi.aniworldandroid.download.OfflineCovers
import io.github.emanschi.aniworldandroid.notify.EpisodeWatcher
import io.github.emanschi.aniworldandroid.notify.RefreshWorker
import io.github.emanschi.aniworldandroid.notify.StreakReminderScheduler
import io.github.emanschi.aniworldandroid.sync.SettingsSync
import io.github.emanschi.aniworldandroid.sync.SyncService
import io.github.emanschi.aniworldandroid.ui.tutorial.TutorialGate
import io.github.emanschi.aniworldandroid.widget.WidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.emanschi.aniworldandroid.player.PlaybackCoordinator
import io.github.emanschi.aniworldandroid.update.UpdateManager

/**
 * Gemeinsame Objekte der App (Gegenstück zu `AppEnvironment` unter iOS). Screens bekommen sie über
 * ihre ViewModels bzw. [io.github.emanschi.aniworldandroid.ui.LocalAppContainer].
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Letzte Schritte und Fehler für „Fehler melden“; bleibt auf dem Gerät. */
    val log = EventLog(appContext.filesDir.resolve("events.json")).also { it.add(LogStep.AppStarted) }
    val network = NetworkStatus(appContext)

    /** Optionales aniworld.to-Login; liefert auch die Cookies für alle Anfragen an die Seite. */
    val auth = AuthStore(appContext)
    val service: AniworldService = AniworldClient(
        http = HttpClient(OkHttpTransport(cookieJar = auth)),
        genreCacheDirectory = appContext.cacheDir.resolve("genres"),
    )
    /** Gab es schon Daten, ist das kein Erststart (für die Patchnotes nach einem Update). */
    val hadLibraryBefore = appContext.filesDir.resolve("library.json").exists()
    val library = LibraryRepository(appContext.filesDir.resolve("library.json"))
    val updates = UpdateManager(
        appContext,
        runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull() ?: "0.0.0",
        log,
    )
    val announcements = AnnouncementCenter(appContext, updates.version)
    val settings = SettingsRepository(appContext.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val stats = StatsRepository(appContext.filesDir.resolve("stats.json"), appContext.noBackupFilesDir.resolve("device-id"), appContext.getSharedPreferences("stats", Context.MODE_PRIVATE))
    val playback = PlaybackCoordinator(appContext, service, library)
    val covers = OfflineCovers(appContext.filesDir.resolve("download-covers"), service)
    val downloads = DownloadRepository(appContext, service, settings, library, network, covers, log)
        .also { d -> playback.downloadedEpisodes = { slug -> d.completedEpisodes(slug) } }
    /** Liefert Streams und Downloads im WLAN an Chromecast-Empfänger aus (nur während des Castens aktiv). */
    val castProxy by lazy { io.github.emanschi.aniworldandroid.cast.CastStreamProxy(downloads) }
    val episodeWatcher = EpisodeWatcher(appContext, service, library, settings)
    val streakReminders = StreakReminderScheduler(appContext, stats, settings).also { it.start() }

    /** Von einem Tap auf eine „Neue Folge“-Mitteilung gesetzt; die Oberfläche öffnet die Serie. */
    val pendingOpenSeries = MutableStateFlow<SeriesSummary?>(null)
    /** Von einem Tap auf das Statistik-Widget gesetzt. */
    val pendingOpenStats = MutableStateFlow(false)
    val widgets = WidgetUpdater(appContext, this).also { it.start() }
    private val settingsSync = SettingsSync(settings, appContext.filesDir.resolve("settings-sync.json")).apply {
        onApplied = { RefreshWorker.schedule(appContext, settings) }
    }
    val sync = SyncService(appContext, library, stats, settingsSync, log).also { it.start() }

    /** „Tutorial ansehen“ in den Einstellungen. */
    val tutorial = TutorialGate(appContext.getSharedPreferences("tutorial", Context.MODE_PRIVATE))

    /** Ein nachgeladenes Cover; die Bibliothek übernimmt es für Favoriten und Verlauf. */
    fun onCoverRefreshed(series: SeriesSummary) = library.refreshCover(series)
}
