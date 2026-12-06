package io.github.emanschi.aniworldandroid

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
        setContent {
            AniworldTheme {
                AppRoot((application as AniworldApplication).container)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Bei jedem Start bzw. jeder Rückkehr nach Updates suchen (höchstens einmal pro Minute).
        (application as AniworldApplication).container.updates.check()
    }

    override fun onStop() {
        super.onStop()
        // Bibliothek sofort sichern, falls das System die App im Hintergrund beendet.
        (application as AniworldApplication).container.library.flush()
    }
}
