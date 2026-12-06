package io.github.emanschi.aniworldandroid

import android.content.Context
import io.github.emanschi.aniworldandroid.core.AniworldClient
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.http.HttpClient
import io.github.emanschi.aniworldandroid.core.http.OkHttpTransport
import io.github.emanschi.aniworldandroid.data.AuthStore
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import io.github.emanschi.aniworldandroid.player.PlaybackCoordinator

/**
 * Gemeinsame Objekte der App (Gegenstück zu `AppEnvironment` unter iOS). Screens bekommen sie über
 * ihre ViewModels bzw. [io.github.emanschi.aniworldandroid.ui.LocalAppContainer].
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Optionales aniworld.to-Login; liefert auch die Cookies für alle Anfragen an die Seite. */
    val auth = AuthStore(appContext)
    val service: AniworldService = AniworldClient(
        http = HttpClient(OkHttpTransport(cookieJar = auth)),
        genreCacheDirectory = appContext.cacheDir.resolve("genres"),
    )
    val library = LibraryRepository(appContext.filesDir.resolve("library.json"))
    val settings = SettingsRepository(appContext.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val playback = PlaybackCoordinator(appContext, service, library)

    /** Ein nachgeladenes Cover; die Bibliothek übernimmt es für Favoriten und Verlauf. */
    fun onCoverRefreshed(series: SeriesSummary) = library.refreshCover(series)
}
