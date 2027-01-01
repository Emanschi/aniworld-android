package io.github.emanschi.aniworldandroid

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.emanschi.aniworldandroid.notify.Notifier
import io.github.emanschi.aniworldandroid.notify.RefreshWorker
import io.github.emanschi.aniworldandroid.widget.WidgetUpdater
import kotlinx.coroutines.launch
import io.github.emanschi.aniworldandroid.ui.AppRoot
import io.github.emanschi.aniworldandroid.ui.theme.AniworldTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Die App ist immer dunkel: helle Symbole in Status- und Navigationsleiste.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            AniworldTheme {
                AppRoot((application as AniworldApplication).container)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Bei jedem Start bzw. jeder Rückkehr nach Updates suchen (höchstens einmal pro Minute).
        val container = (application as AniworldApplication).container
        container.updates.check()
        container.announcements.check()
        // Neue Folgen beim Öffnen prüfen (höchstens alle 30 Minuten) und Hintergrund-Prüfung planen.
        lifecycleScope.launch { container.episodeWatcher.runIfDue() }
        RefreshWorker.schedule(this, container.settings)
        container.sync.onForeground()
        container.downloads.resumeInterrupted()
        container.downloads.refill.refillAllIfDue()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val container = (application as AniworldApplication).container
        Notifier.seriesFrom(intent)?.let { container.pendingOpenSeries.value = it }
        if (intent?.getStringExtra(WidgetUpdater.EXTRA_OPEN) == WidgetUpdater.OPEN_STATS) container.pendingOpenStats.value = true
    }

    override fun onStop() {
        super.onStop()
        // Bibliothek sofort sichern, falls das System die App im Hintergrund beendet.
        val container = (application as AniworldApplication).container
        container.library.flush()
        container.sync.onBackground()
        container.streakReminders.reschedule()
        container.widgets.requestUpdate()
    }
}
