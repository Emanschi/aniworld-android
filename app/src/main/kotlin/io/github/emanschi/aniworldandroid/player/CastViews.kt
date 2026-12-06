package io.github.emanschi.aniworldandroid.player

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.cast.CastUiState
import io.github.emanschi.aniworldandroid.ui.components.CoverImage
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import kotlinx.coroutines.delay

/** Ab Android 17 braucht der Zugriff auf Geräte im WLAN eine eigene Berechtigung. */
private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
private const val LOCAL_NETWORK_SDK = 37

/** Gerätewahl „Auf Fernseher streamen“ (Gegenstück zu `CastDevicePicker`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastDevicesSheet(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    val devices by vm.cast.discovery.devices.collectAsStateWithLifecycle()
    val searching by vm.cast.discovery.searching.collectAsStateWithLifecycle()
    val needsPermission = Build.VERSION.SDK_INT >= LOCAL_NETWORK_SDK
    var permitted by remember {
        mutableStateOf(!needsPermission || ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    LaunchedEffect(Unit) { if (!permitted) launcher.launch(LOCAL_NETWORK_PERMISSION) }
    if (permitted) {
        DisposableEffect(Unit) {
            vm.cast.discovery.start()
            onDispose { vm.cast.discovery.stop() }
        }
    }

    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AniworldColors.SurfaceHigh) {
        LazyColumn(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Auf Fernseher streamen", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            if (cast.isActive) {
                item {
                    Row(
                        Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(14.dp)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.CastConnected, null, tint = AniworldColors.Accent)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(cast.deviceName, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (cast.phase == CastUiState.Phase.Connecting) "Verbinde…" else "Wird abgespielt",
                                color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { vm.stopCasting(); onDismiss() }) {
                            Icon(Icons.Outlined.StopCircle, null, tint = AniworldColors.AccentPink, modifier = Modifier.size(18.dp))
                            Text("Streamen beenden", color = AniworldColors.AccentPink, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
            item { SectionTitle("Chromecast & Google TV") }
            when {
                !permitted -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "AniWorld braucht Zugriff auf Geräte im lokalen Netzwerk, um Fernseher zu finden.",
                            color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = { launcher.launch(LOCAL_NETWORK_PERMISSION) }) {
                            Text("Zugriff erlauben", color = AniworldColors.Accent)
                        }
                    }
                }
                devices.isEmpty() -> item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                        if (searching) CircularProgressIndicator(Modifier.size(18.dp), color = AniworldColors.Accent, strokeWidth = 2.dp)
                        Text(
                            if (searching) "Suche nach Geräten im WLAN…" else "Keine Geräte gefunden.",
                            color = AniworldColors.TextSecondary, modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
                else -> items(devices, key = { it.id }) { device ->
                    val current = cast.isActive && cast.deviceId == device.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(AniworldColors.Surface, RoundedCornerShape(14.dp))
                            .clickable { if (!current) vm.startCasting(device); onDismiss() }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Tv, null, tint = Color.White)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(device.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            device.model?.let { Text(it, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall) }
                        }
                        if (current) Icon(Icons.Filled.Check, null, tint = AniworldColors.Accent)
                    }
                }
            }
            item {
                Text(
                    "Handy und Fernseher müssen im selben WLAN sein. Während des Streamens liefert dein Handy das Video " +
                        "an den Fernseher, lass die App deshalb geöffnet oder sperr nur den Bildschirm.",
                    color = AniworldColors.TextTertiary, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), color = AniworldColors.TextTertiary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
}

/**
 * Anzeige statt des Videos, solange die Folge auf dem Fernseher läuft (Gegenstück zur „Fernbedienung“).
 * Die normalen Bedienelemente des Players liegen darüber und steuern den Fernseher.
 */
@Composable
fun CastBackdrop(vm: PlayerViewModel, state: PlayerUiState, modifier: Modifier = Modifier) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    Box(modifier.fillMaxSize().background(AniworldColors.Background)) {
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            CoverImage(state.series.coverUrl, state.series.title, Modifier.width(120.dp))
            Column(Modifier.widthIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CastConnected, null, tint = AniworldColors.Accent, modifier = Modifier.size(20.dp))
                    Text(
                        when {
                            cast.phase == CastUiState.Phase.Connecting -> "Verbinde mit ${cast.deviceName}…"
                            cast.isPaused -> "Pausiert auf ${cast.deviceName}"
                            else -> "Läuft auf ${cast.deviceName}"
                        },
                        color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                cast.volume?.let { level ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Outlined.VolumeUp, "Lautstärke des Fernsehers", tint = AniworldColors.TextSecondary, modifier = Modifier.size(20.dp))
                        Slider(
                            value = level.toFloat(),
                            onValueChange = { vm.cast.setVolume(it.toDouble()) },
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AniworldColors.Accent),
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                    }
                }
                TextButton(onClick = vm::stopCasting, modifier = Modifier.padding(start = 0.dp)) {
                    Icon(Icons.Outlined.StopCircle, null, tint = AniworldColors.AccentPink, modifier = Modifier.size(18.dp))
                    Text("Streamen beenden", color = AniworldColors.AccentPink, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

/** Hinweis (z. B. Standard-Player statt eigenem Empfänger) und Fehler des Castens. */
@Composable
fun CastMessages(vm: PlayerViewModel, modifier: Modifier = Modifier) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    val notice = cast.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(5000)
            vm.cast.clearNotice()
        }
    }
    val text = cast.error ?: notice ?: return
    val isError = cast.error != null
    Row(
        modifier
            .widthIn(max = 520.dp)
            .background(AniworldColors.SurfaceHigh.copy(alpha = 0.95f), RoundedCornerShape(14.dp))
            .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (isError) Icons.Outlined.WarningAmber else Icons.Outlined.Cast, null,
            tint = if (isError) Color(0xFFFFA726) else AniworldColors.Accent, modifier = Modifier.size(20.dp),
        )
        Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Start, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 10.dp))
        IconButton(onClick = { if (isError) vm.cast.dismissError() else vm.cast.clearNotice() }) {
            Icon(Icons.Filled.Close, "Schließen", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        }
    }
}
