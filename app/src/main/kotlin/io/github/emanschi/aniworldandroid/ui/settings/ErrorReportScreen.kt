package io.github.emanschi.aniworldandroid.ui.settings

import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import io.github.emanschi.aniworldandroid.AppContainer
import io.github.emanschi.aniworldandroid.core.diagnostics.ErrorReport
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import kotlinx.coroutines.launch

private fun createReport(container: AppContainer): ErrorReport {
    val net = container.network.current
    val connection = if (!net.isOnline) "offline" else if (net.usesMobileData) "mobile Daten" else "WLAN"
    return ErrorReport.create(
        container.log.events,
        listOf("App ${container.updates.version}", "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, $connection"),
    )
}

/** „Fehler melden“: zeigt den ganzen Bericht. Nichts verlässt das Gerät, bis der User ihn selbst abschickt. */
@Composable
fun ErrorReportScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf(createReport(container)) }
    var copied by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(AniworldColors.Background)) {
        BackBar("Fehler melden", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsSection(
                null,
                "GitHub öffnet sich mit dem Bericht im Textfeld. Schreib kurz dazu, was passiert ist, und schicke ihn ab. Dafür " +
                    "brauchst du ein GitHub-Konto, und die Meldung ist öffentlich. Bleibt das Textfeld leer, kopiere den Bericht " +
                    "hier und füge ihn dort ein.",
            ) {
                SettingsRow("Auf GitHub melden", icon = Icons.Outlined.OpenInNew, onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, report.issueUrl.toUri())) }
                })
                RowDivider()
                SettingsRow(if (copied) "Kopiert" else "Bericht kopieren", icon = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Fehlerbericht", report.text))) }
                    copied = true
                })
            }
            SettingsSection(
                "Das steht im Bericht",
                "Die App merkt sich die letzten Schritte und Fehler bis zu 7 Tage, nur auf diesem Gerät. Serien, Suchbegriffe, Konto " +
                    "und IP-Adresse sind nicht dabei. Von selbst sendet sie nichts.",
            ) {
                SelectionContainer {
                    Text(
                        report.text, color = AniworldColors.TextSecondary, fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
            SettingsSection(null) {
                SettingsRow("Aufzeichnung löschen", icon = Icons.Outlined.Delete, color = AniworldColors.AccentPink, onClick = { confirmClear = true })
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            title = "Aufzeichnung löschen?", text = "Die gemerkten Schritte und Fehler werden entfernt.", confirm = "Löschen",
            onConfirm = { container.log.clear(); report = createReport(container); copied = false },
            onDismiss = { confirmClear = false },
        )
    }
}

/** Kleines „Fehler melden“ unter einer Fehlermeldung. */
@Composable
fun ReportErrorButton(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = modifier) {
        Icon(Icons.Outlined.BugReport, contentDescription = null, tint = AniworldColors.TextSecondary, modifier = Modifier.padding(end = 6.dp))
        Text("Fehler melden", color = AniworldColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ErrorReportScreen(onBack = { open = false })
        }
    }
}
