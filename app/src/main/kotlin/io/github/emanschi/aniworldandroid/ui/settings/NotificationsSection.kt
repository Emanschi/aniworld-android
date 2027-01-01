package io.github.emanschi.aniworldandroid.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.data.AppSettings
import io.github.emanschi.aniworldandroid.notify.Notifier
import io.github.emanschi.aniworldandroid.notify.RefreshWorker
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.RowDivider
import io.github.emanschi.aniworldandroid.ui.components.SettingsRow
import io.github.emanschi.aniworldandroid.ui.components.SettingsSection
import io.github.emanschi.aniworldandroid.ui.components.SwitchRow
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private fun formatMinutes(minutes: Int) = String.format(Locale.GERMANY, "%02d:%02d Uhr", minutes / 60, minutes % 60)

/** Abschnitt „Mitteilungen“ (Gegenstück zu `NotificationsSection`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsSettingsSection() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val checking by container.episodeWatcher.isChecking.collectAsStateWithLifecycle()
    val lastCheck by container.episodeWatcher.lastCheckAt.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(Notifier.canNotify(context)) }
    var pickTime by remember { mutableStateOf(false) }

    // Nach der Rückkehr aus den System-Einstellungen neu prüfen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) allowed = Notifier.canNotify(context) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = Notifier.canNotify(context)
        if (allowed) afterGrant?.invoke()
        afterGrant = null
    }

    /** Fragt bei Bedarf die Berechtigung an und führt [then] aus, sobald Mitteilungen erlaubt sind. */
    fun requestThen(then: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Notifier.canNotify(context)) {
            afterGrant = then
            runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        } else {
            then()
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        container.settings.update(transform)
        RefreshWorker.schedule(context, container.settings)
    }

    SettingsSection(
        "Mitteilungen",
        "Die Favoriten werden etwa alle drei Stunden im Hintergrund auf neue Folgen geprüft, ohne Server. Die Markierung am Cover " +
            "erscheint auch ohne Mitteilungen. " +
            "Android entscheidet, wann genau; mit Energiesparen kann es länger dauern.",
    ) {
        SwitchRow("Neue Folgen meiner Favoriten", settings.notifyNewEpisodes, { v ->
            update { it.copy(notifyNewEpisodes = v) }
            if (v) requestThen { container.episodeWatcher.launchCheck() }
        })
        RowDivider()
        SwitchRow("Neue App-Version", settings.notifyAppUpdates, { v ->
            update { it.copy(notifyAppUpdates = v) }
            if (v) requestThen {}
        })
        RowDivider()
        SwitchRow("Ankündigungen", settings.notifyAnnouncements, { v ->
            update { it.copy(notifyAnnouncements = v) }
            if (v) requestThen {}
        })
        RowDivider()
        SwitchRow("Streak-Erinnerung", settings.streakReminders, { v ->
            update { it.copy(streakReminders = v) }
            if (v) requestThen { container.streakReminders.reschedule() }
        })
        if (settings.streakReminders) {
            RowDivider()
            SettingsRow("Uhrzeit", icon = Icons.Outlined.Schedule, value = formatMinutes(settings.streakReminderMinutes), onClick = { pickTime = true })
        }
        val anyOn = settings.notifyNewEpisodes || settings.notifyAppUpdates || settings.notifyAnnouncements || settings.streakReminders
        if (anyOn && !allowed) {
            RowDivider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    "Mitteilungen sind für AniWorld in den Android-Einstellungen ausgeschaltet.",
                    color = AniworldColors.AccentPink, style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { Notifier.openSettings(context) }) { Text("Android-Einstellungen öffnen", color = AniworldColors.Accent) }
            }
        }
        if (settings.notifyNewEpisodes) {
            RowDivider()
            val last = lastCheck?.atZone(ZoneId.systemDefault())
                ?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.GERMANY))
                ?: "Noch nie"
            SettingsRow(
                "Jetzt prüfen",
                icon = Icons.Outlined.Refresh,
                value = if (checking) null else "Zuletzt: $last",
                onClick = { if (!checking) container.episodeWatcher.launchCheck() },
                trailing = if (checking) {
                    { CircularProgressIndicator(Modifier.size(18.dp), color = AniworldColors.Accent, strokeWidth = 2.dp) }
                } else null,
            )
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(settings.streakReminderMinutes / 60, settings.streakReminderMinutes % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text("Uhrzeit der Erinnerung") },
            text = { Box { TimePicker(state) } },
            confirmButton = {
                TextButton(onClick = {
                    container.settings.update { it.copy(streakReminderMinutes = state.hour * 60 + state.minute) }
                    pickTime = false
                }) { Text("Fertig", color = AniworldColors.Accent) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Abbrechen") } },
        )
    }
}
