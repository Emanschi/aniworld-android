package io.github.emanschi.aniworldandroid.ui.settings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import io.github.emanschi.aniworldandroid.data.AuthStore
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors

/**
 * Anmeldung auf aniworld.to in einer WebView (Gegenstück zu `AniworldLoginSheet`). Sobald das
 * Login-Cookie gesetzt ist, wird es übernommen und die Seite schließt sich.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onClose: () -> Unit, onSignedIn: () -> Unit = onClose) {
    val auth = LocalAppContainer.current.auth
    var loading by remember { mutableStateOf(true) }
    var missingHint by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var done by remember { mutableStateOf(false) }

    fun check(closeIfMissing: Boolean) {
        if (done) return
        CookieManager.getInstance().flush()
        if (auth.captureFromWebView()) {
            done = true
            onSignedIn()
        } else if (closeIfMissing) {
            missingHint = true
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        BackBar("AniWorld-Konto", onBack = onClose) {
            IconButton(onClick = { loading = true; webView?.loadUrl(AuthStore.LOGIN_URL) }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Seite neu laden", tint = Color.White)
            }
            TextButton(onClick = { check(closeIfMissing = true) }) { Text("Fertig", color = AniworldColors.Accent) }
        }
        Row(
            Modifier.fillMaxWidth().background(AniworldColors.Surface).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.AccountCircle, contentDescription = null, tint = AniworldColors.Accent)
            Text(
                "Melde dich einmal bei aniworld.to an. Dein Login-Token bleibt lokal auf dem Gerät und verhindert die " +
                    "Sicherheitsprüfung bei Streams.",
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = HttpDefaults.USER_AGENT
                        settings.setSupportMultipleWindows(false)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        CookieManager.getInstance().setAcceptCookie(true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val url = request.url
                                val scheme = url.scheme?.lowercase()
                                if (scheme != "http" && scheme != "https") return true
                                return !AuthStore.isAllowedHost(url.host.orEmpty())
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                loading = true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                check(closeIfMissing = false)
                            }
                        }
                        loadUrl(AuthStore.LOGIN_URL)
                        webView = this
                    }
                },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxSize(),
            )
            if (loading) {
                Column(
                    Modifier.align(Alignment.Center).background(AniworldColors.SurfaceHigh, MaterialTheme.shapes.medium).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = AniworldColors.Accent)
                    Text("Lade Anmeldung…", color = Color.White)
                }
            }
        }
    }

    if (missingHint) {
        AlertDialog(
            onDismissRequest = { missingHint = false },
            title = { Text("Anmeldung noch nicht abgeschlossen") },
            text = { Text("Es wurde noch kein Login-Cookie gefunden. Melde dich zuerst auf der Seite an oder tippe auf „Schließen“.") },
            confirmButton = { TextButton(onClick = { missingHint = false }) { Text("Weiter anmelden") } },
            dismissButton = { TextButton(onClick = { missingHint = false; onClose() }) { Text("Schließen") } },
        )
    }
}
