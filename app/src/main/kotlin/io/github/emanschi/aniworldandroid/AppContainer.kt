package io.github.emanschi.aniworldandroid

import android.content.Context
import io.github.emanschi.aniworldandroid.core.AniworldClient
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.SeriesSummary

/**
 * Gemeinsame Objekte der App (Gegenstück zu `AppEnvironment` unter iOS). Screens bekommen sie über
 * ihre ViewModels; weitere Teile (Bibliothek, Einstellungen, Wiedergabe) kommen mit den nächsten Schritten.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val service: AniworldService = AniworldClient(genreCacheDirectory = appContext.cacheDir.resolve("genres"))

    /** Ein nachgeladenes Cover; die Bibliothek übernimmt es für Favoriten und Verlauf. */
    fun onCoverRefreshed(series: SeriesSummary) {
        coverListeners.forEach { it(series) }
    }

    private val coverListeners = mutableListOf<(SeriesSummary) -> Unit>()
}
