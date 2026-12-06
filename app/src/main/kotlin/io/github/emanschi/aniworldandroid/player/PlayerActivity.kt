package io.github.emanschi.aniworldandroid.player

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.emanschi.aniworldandroid.AniworldApplication
import io.github.emanschi.aniworldandroid.ui.theme.AniworldTheme

/**
 * Vollbild-Player im Querformat. Gestartet wird er nur über den [PlaybackCoordinator]; die Sitzung
 * kommt von dort.
 */
class PlayerActivity : ComponentActivity() {
    private val container get() = (application as AniworldApplication).container

    private val vm: PlayerViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = container
                PlayerViewModel(this@PlayerActivity, c.service, c.library, c.settings, c.playback, checkNotNull(c.playback.session.value))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Nach einem Prozess-Neustart gibt es keine Sitzung mehr.
        if (container.playback.session.value == null) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        setContent {
            AniworldTheme {
                PlayerScreen(vm, onClose = { finish() })
            }
        }
    }

    /** Eine neue Folge wurde gestartet, während der Player offen ist: alles neu aufbauen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModelStore.clear()
        recreate()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStop() {
        super.onStop()
        // Hintergrund-Wiedergabe kommt mit 2.7; bis dahin pausieren und sichern.
        if (!isFinishing) {
            vm.player.pause()
            vm.saveProgress()
            container.library.flush()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) container.playback.dismiss()
    }
}
