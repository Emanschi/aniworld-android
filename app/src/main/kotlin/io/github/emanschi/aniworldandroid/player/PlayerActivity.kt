package io.github.emanschi.aniworldandroid.player

import android.view.KeyEvent
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
                PlayerViewModel(this@PlayerActivity, c.service, c.library, c.settings, c.playback, c.downloads, c.stats, c.network, c.covers, c.log, checkNotNull(c.playback.session.value), c.castProxy)
            }
        }
    }

    private val inPip = mutableStateOf(false)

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
                CompositionLocalProvider(LocalAppContainer provides container) {
                    PlayerScreen(vm, inPip = inPip.value, onClose = { finish() })
                }
            }
        }
        // Beim Abspielen wechselt der Player beim Verlassen der App automatisch in Bild im Bild.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Beim Casten läuft die Folge auf dem Fernseher: kein Bild im Bild.
                kotlinx.coroutines.flow.combine(vm.state, vm.cast.state) { s, c -> s.isPlaying && !c.isActive }
                    .distinctUntilChanged().collect { updatePipParams(it) }
            }
        }
    }

    private fun pipParams(playing: Boolean): PictureInPictureParams {
        val size = vm.player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            Rational(size.width, size.height).takeIf { it.toFloat() in 0.42f..2.38f }
        } else null
        return PictureInPictureParams.Builder()
            .setAspectRatio(ratio ?: Rational(16, 9))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(playing)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun updatePipParams(playing: Boolean) {
        runCatching { setPictureInPictureParams(pipParams(playing)) }
    }

    /** Vor Android 12 gibt es kein automatisches Bild im Bild. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && vm.player.isPlaying) {
            runCatching { enterPictureInPictureMode(pipParams(true)) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        // Bild im Bild geschlossen (nicht vergrößert): Player beenden.
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) {
            vm.player.pause()
            finish()
        }
    }

    /** Eine neue Folge wurde gestartet, während der Player offen ist: alles neu aufbauen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModelStore.clear()
        recreate()
    }

    /** Beim Casten regeln die Lautstärketasten den Fernseher. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val step = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> 0.05
            KeyEvent.KEYCODE_VOLUME_DOWN -> -0.05
            else -> return super.onKeyDown(keyCode, event)
        }
        if (container.playback.session.value == null || !vm.cast.isActive) return super.onKeyDown(keyCode, event)
        vm.cast.setVolume((vm.cast.state.value.volume ?: 0.5) + step)
        return true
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
        // Die Wiedergabe läuft im Hintergrund weiter (PlaybackService); nur den Fortschritt sichern.
        if (!isFinishing) {
            vm.saveProgress()
            container.library.flush()
            container.stats.flush()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) container.playback.dismiss()
    }
}
