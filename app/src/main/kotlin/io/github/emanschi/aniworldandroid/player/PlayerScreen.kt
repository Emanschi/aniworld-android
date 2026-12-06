package io.github.emanschi.aniworldandroid.player

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.List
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import kotlinx.coroutines.delay
import java.util.Locale

private enum class Sheet { Options, Episodes }

/** Player-Oberfläche (Gegenstück zu `PlayerScreen` mit den Bedienelementen aus `Controls/`). */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: PlayerViewModel, onClose: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var controlsVisible by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var interaction by remember { mutableStateOf(0) }
    BackHandler(onBack = onClose)

    // Bedienelemente blenden sich beim Abspielen nach ein paar Sekunden aus.
    LaunchedEffect(controlsVisible, state.isPlaying, state.isScrubbing, sheet, interaction) {
        if (controlsVisible && state.isPlaying && !state.isScrubbing && sheet == null) {
            delay(3500)
            controlsVisible = false
        }
    }
    fun touch() { interaction++ }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = vm.player
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
            },
            update = {
                it.resizeMode = if (state.zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize(),
        )
        // Tippen blendet die Bedienelemente ein/aus.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controlsVisible = !controlsVisible },
        )

        if (state.isBuffering && state.loading == null && state.error == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Color.White)
        }

        AnimatedVisibility(controlsVisible || state.loading != null || state.error != null, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                TopBar(state, onClose, onOptions = { sheet = Sheet.Options; touch() }, modifier = Modifier.align(Alignment.TopCenter))
                when {
                    state.error != null -> ErrorView(state.error!!, vm::retry, vm::tryOtherHoster, Modifier.align(Alignment.Center))
                    state.loading != null -> LoadingView(state.loading!!, Modifier.align(Alignment.Center))
                    else -> CenterControls(state, vm, ::touch, Modifier.align(Alignment.Center))
                }
                if (state.loading == null && state.error == null) {
                    BottomBar(
                        state, vm, ::touch,
                        onEpisodes = { sheet = Sheet.Episodes; touch() },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    when (sheet) {
        Sheet.Options -> OptionsSheet(state, vm) { sheet = null }
        Sheet.Episodes -> EpisodesSheet(state, onPick = { vm.playEpisode(it); sheet = null }) { sheet = null }
        null -> Unit
    }
}

@Composable
private fun TopBar(state: PlayerUiState, onClose: () -> Unit, onOptions: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.Filled.Close, "Schließen", onClose)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(state.series.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ep = state.episode
            val sub = listOf(ep.code, ep.title.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
            Text(sub, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundIcon(Icons.Outlined.Settings, "Optionen", onOptions)
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, description: String, onClick: () -> Unit, size: Int = 44, iconSize: Int = 22, enabled: Boolean = true) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(size.dp).background(Color.Black.copy(alpha = 0.35f), CircleShape),
    ) {
        Icon(icon, contentDescription = description, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f), modifier = Modifier.size(iconSize.dp))
    }
}

@Composable
private fun CenterControls(state: PlayerUiState, vm: PlayerViewModel, touch: () -> Unit, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.Filled.SkipPrevious, "Vorherige Folge", { vm.playPrevious(); touch() }, enabled = state.hasPrevious)
        RoundIcon(Icons.Filled.Replay10, "10 Sekunden zurück", { vm.seekBy(-10.0); touch() }, size = 52, iconSize = 30)
        RoundIcon(
            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (state.isPlaying) "Pause" else "Abspielen",
            { vm.togglePlayPause(); touch() },
            size = 72, iconSize = 42,
        )
        RoundIcon(Icons.Filled.Forward10, "10 Sekunden vor", { vm.seekBy(10.0); touch() }, size = 52, iconSize = 30)
        RoundIcon(Icons.Filled.SkipNext, "Nächste Folge", { vm.playNext(); touch() }, enabled = state.hasNext)
    }
}

@Composable
private fun BottomBar(state: PlayerUiState, vm: PlayerViewModel, touch: () -> Unit, onEpisodes: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Format.time(state.position), color = Color.White, fontSize = 12.sp, modifier = Modifier.width(56.dp))
            Slider(
                value = state.position.toFloat().coerceIn(0f, state.duration.toFloat().coerceAtLeast(1f)),
                onValueChange = { vm.scrub(it.toDouble()); touch() },
                onValueChangeFinished = vm::endScrubbing,
                valueRange = 0f..state.duration.toFloat().coerceAtLeast(1f),
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = AniworldColors.Accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                ),
            )
            Text(
                "-" + Format.time((state.duration - state.position).coerceAtLeast(0.0)),
                color = Color.White, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.width(56.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(rateText(state.rate)) {
                val rates = PlayerViewModel.Rates
                vm.setRate(rates[(rates.indexOf(state.rate) + 1).mod(rates.size)]); touch()
            }
            state.currentLanguage?.let { Pill(it.shortName) { } }
            state.currentHoster?.let { Pill(it) { } }
            Spacer(Modifier.weight(1f))
            if (state.seasonEpisodes.size > 1) RoundIcon(Icons.AutoMirrored.Outlined.List, "Folgen", onEpisodes, size = 40, iconSize = 20)
            RoundIcon(
                if (state.zoomed) Icons.Outlined.FitScreen else Icons.Outlined.AspectRatio,
                if (state.zoomed) "Ganzes Bild" else "Bild füllen",
                { vm.toggleZoom(); touch() }, size = 40, iconSize = 20,
            )
        }
    }
}

private fun rateText(rate: Float) = if (rate == 1f) "1×" else String.format(Locale.GERMAN, "%s×", rate.toString().trimEnd('0').trimEnd('.').replace('.', ','))

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.15f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun LoadingView(text: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(color = Color.White)
        Text(text, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun ErrorView(message: String, onRetry: () -> Unit, onOtherHoster: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(horizontal = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, color = Color.White, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onRetry) { Text("Erneut versuchen", color = AniworldColors.Accent) }
            TextButton(onClick = onOtherHoster) { Text("Anderen Hoster", color = AniworldColors.Accent) }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionsSheet(state: PlayerUiState, vm: PlayerViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AniworldColors.SurfaceHigh) {
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            if (state.languages.size > 1) {
                item { SheetHeader("Sprache") }
                items(state.languages) { lang ->
                    SheetRow(lang.displayName, lang == state.currentLanguage) { vm.switchLanguage(lang); onDismiss() }
                }
            }
            if (state.hosters.size > 1) {
                item { SheetHeader("Hoster") }
                items(state.hosters) { name ->
                    SheetRow(name, name == state.currentHoster) { vm.switchHoster(name); onDismiss() }
                }
            }
            item { SheetHeader("Geschwindigkeit") }
            items(PlayerViewModel.Rates) { rate ->
                SheetRow(rateText(rate), rate == state.rate) { vm.setRate(rate); onDismiss() }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodesSheet(state: PlayerUiState, onPick: (EpisodeRef) -> Unit, onDismiss: () -> Unit) {
    val index = state.seasonEpisodes.indexOfFirst { it.id == state.episode.id }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = index)
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AniworldColors.SurfaceHigh) {
        SheetHeader(if (state.episode.season == 0) "Filme" else "Staffel ${state.episode.season}")
        LazyColumn(state = listState, modifier = Modifier.padding(bottom = 24.dp)) {
            items(state.seasonEpisodes, key = { it.id }) { ep ->
                val title = ep.title.trim().ifEmpty { if (ep.season == 0) "Film ${ep.number}" else "Folge ${ep.number}" }
                SheetRow("${ep.number}. $title", ep.id == state.episode.id, enabled = !ep.isUpcoming) { onPick(ep) }
            }
        }
    }
}

@Composable
private fun SheetHeader(text: String) {
    Text(text, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp))
}

@Composable
private fun SheetRow(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Ausgewählt", tint = AniworldColors.Accent)
    }
}

