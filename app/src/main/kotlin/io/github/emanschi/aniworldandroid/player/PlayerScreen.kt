package io.github.emanschi.aniworldandroid.player

import android.view.WindowManager
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Bedtime
import io.github.emanschi.aniworldandroid.core.player.SleepTimer
import io.github.emanschi.aniworldandroid.ui.settings.ErrorReportScreen
import androidx.compose.material.icons.filled.CheckCircle
import android.app.Activity
import android.media.AudioManager
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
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
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.settings.LoginScreen
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import kotlinx.coroutines.delay
import java.util.Locale

private enum class Sheet { Options, Episodes, Cast, Sleep }

/** Kurze Rückmeldung zu Doppeltippen oder Wischen. */
private sealed interface GestureFeedback {
    data class Seek(val seconds: Int) : GestureFeedback
    data class Brightness(val level: Float) : GestureFeedback
    data class Volume(val level: Float) : GestureFeedback
}

/** Player-Oberfläche (Gegenstück zu `PlayerScreen` mit den Bedienelementen aus `Controls/`). */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: PlayerViewModel, inPip: Boolean, onClose: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    var controlsVisible by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var interaction by remember { mutableStateOf(0) }
    var feedback by remember { mutableStateOf<GestureFeedback?>(null) }
    var loginOpen by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    val container = LocalAppContainer.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val signedIn by container.auth.isSignedIn.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    BackHandler { if (reportOpen) reportOpen = false else if (loginOpen) loginOpen = false else if (editorOpen) editorOpen = false else onClose() }

    // Nur solange etwas läuft oder lädt; pausiert (z. B. vom Schlaf-Timer) darf der Bildschirm ausgehen.
    val keepScreenOn = state.isPlaying || state.isBuffering || state.loading != null || state.countdown != null
    LaunchedEffect(keepScreenOn) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (keepScreenOn) activity?.window?.addFlags(flag) else activity?.window?.clearFlags(flag)
    }
    LaunchedEffect(controlsVisible) { vm.setControlsVisible(controlsVisible) }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(800)
            feedback = null
        }
    }
    // Bedienelemente blenden sich beim Abspielen nach ein paar Sekunden aus.
    LaunchedEffect(controlsVisible, state.isPlaying, state.isScrubbing, sheet, interaction, editorOpen) {
        if (controlsVisible && state.isPlaying && !state.isScrubbing && sheet == null && !editorOpen && !cast.isActive) {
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
        // Beim Casten statt des (pausierten) Videos: wo die Folge läuft, Lautstärke, Beenden.
        if (cast.isActive && !inPip) CastBackdrop(state)
        if (inPip) return@Box
        // Tippen blendet die Bedienelemente ein/aus, Doppeltippen spult ±10 s, Wischen links/rechts
        // ändert Helligkeit bzw. Lautstärke.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { offset ->
                            val forward = offset.x > size.width / 2
                            val previous = (feedback as? GestureFeedback.Seek)?.seconds ?: 0
                            val total = if (previous != 0 && (previous > 0) == forward) previous + (if (forward) 10 else -10) else if (forward) 10 else -10
                            vm.seekBy(if (forward) 10.0 else -10.0)
                            feedback = GestureFeedback.Seek(total)
                        },
                    )
                }
                .pointerInput(Unit) {
                    var left = true
                    var start = 0f
                    var moved = 0f
                    var ignore = false
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            left = offset.x < size.width / 2
                            // Die Ränder gehören dem System (Benachrichtigungen, Gestenleiste).
                            val edge = 50.dp.toPx()
                            ignore = offset.y < edge || offset.y > size.height - edge
                            moved = 0f
                            start = if (left) {
                                activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                            } else if (vm.cast.isActive) {
                                (vm.cast.state.value.volume ?: 0.5).toFloat()
                            } else {
                                audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1).toFloat()
                            }
                        },
                        onVerticalDrag = { change, dy ->
                            if (ignore) return@detectVerticalDragGestures
                            change.consume()
                            moved -= dy / (size.height * 0.8f)
                            val level = (start + moved).coerceIn(0f, 1f)
                            if (left) {
                                activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) } }
                                feedback = GestureFeedback.Brightness(level)
                            } else if (vm.cast.isActive) {
                                // Beim Casten regelt das Wischen die Lautstärke des Fernsehers.
                                vm.cast.setVolume(level.toDouble())
                                feedback = GestureFeedback.Volume(level)
                            } else {
                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(level * max), 0)
                                feedback = GestureFeedback.Volume(level)
                            }
                        },
                    )
                },
        )
        feedback?.let { GestureIndicator(it, Modifier.align(Alignment.Center)) }
        if (cast.isActive) {
            CastPanel(vm, Modifier.align(Alignment.TopCenter).padding(top = 76.dp, start = 24.dp, end = 24.dp))
        }

        if (state.isBuffering && state.loading == null && state.error == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Color.White)
        }

        AnimatedVisibility(controlsVisible || state.loading != null || state.error != null, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    // Bei offenem Intro-Editor rücken die Bedienelemente neben das Feld statt darunter.
                    .padding(end = if (editorOpen) INTRO_EDITOR_WIDTH else 0.dp),
            ) {
                TopBar(
                    state, onClose, onOptions = { sheet = Sheet.Options; touch() },
                    casting = cast.isActive, onCast = { sheet = Sheet.Cast; touch() },
                    onSleepTimer = { sheet = Sheet.Sleep; touch() },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                when {
                    state.error != null -> ErrorView(
                        state.error!!, vm::retry, vm::tryOtherHoster, Modifier.align(Alignment.Center),
                        onReport = { reportOpen = true },
                        onLogin = if (state.verificationRequired && !signedIn) ({ loginOpen = true }) else null,
                    )
                    state.loading != null -> LoadingView(state.loading!!, Modifier.align(Alignment.Center))
                    else -> CenterControls(state, vm, ::touch, Modifier.align(Alignment.Center))
                }
                if (state.loading == null && state.error == null) {
                    BottomBar(
                        state, vm, ::touch,
                        onEpisodes = { sheet = Sheet.Episodes; touch() },
                        onEditIntro = { editorOpen = true; vm.dismissIntroPrompt() },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        // Überspringen, Intro-Hinweis und Countdown liegen über den Bedienelementen.
        val overlayBottom = if (controlsVisible) 110.dp else 24.dp
        when {
            (state.countdown != null || state.offersNext) && !editorOpen -> NextUpCard(
                state, onDismiss = { if (state.countdown != null) vm.cancelCountdown() else vm.hideNextUp() }, onPlay = vm::playNextNow,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = overlayBottom),
            )
            state.skipPill != null && !editorOpen -> SkipPillButton(
                state.skipPill!!, onClick = vm::skipActiveOrIntro,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = overlayBottom),
            )
        }
        state.streakCelebration?.let { days ->
            StreakCelebrationBanner(
                days, onDismiss = vm::dismissStreakCelebration,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
            )
        }
        if (state.introPromptVisible && !editorOpen && state.countdown == null) {
            IntroPromptCard(
                onSet = { vm.dismissIntroPrompt(); editorOpen = true },
                onDismiss = vm::dismissIntroPrompt,
                onMute = vm::muteIntroPromptForSeries,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 24.dp),
            )
        }
        AnimatedVisibility(
            editorOpen,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            IntroEditorPanel(vm, state, onClose = { editorOpen = false })
        }
        if (state.mobileDataWarning) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
                MobileDataCard(
                    state, settings.streamQualityCellular,
                    onQuality = { q -> container.settings.update { it.copy(streamQualityCellular = q) } },
                    onContinue = { vm.acceptMobileData() },
                    onNeverAsk = { vm.acceptMobileData(dontAskAgain = true) },
                    onLater = { vm.downloadLaterOnWifi(); onClose() },
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        CastMessages(vm, Modifier.align(Alignment.TopCenter).padding(top = 72.dp))
        if (loginOpen) {
            LoginScreen(onClose = { loginOpen = false }, onSignedIn = { loginOpen = false; vm.retry() })
        }
        if (reportOpen) ErrorReportScreen(onBack = { reportOpen = false })
    }

    when (sheet) {
        Sheet.Options -> OptionsSheet(state, vm, onSleepTimer = { sheet = Sheet.Sleep }) { sheet = null }
        Sheet.Episodes -> EpisodesSheet(state, onPick = { vm.playEpisode(it); sheet = null }) { sheet = null }
        Sheet.Cast -> CastDevicesSheet(vm) { sheet = null }
        Sheet.Sleep -> SleepTimerSheet(state, vm) { sheet = null }
        null -> Unit
    }
}

@Composable
private fun TopBar(state: PlayerUiState, onClose: () -> Unit, onOptions: () -> Unit, casting: Boolean, onCast: () -> Unit, onSleepTimer: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.Filled.Close, "Schließen", onClose)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(state.series.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ep = state.episode
            val sub = listOf(ep.code, ep.title.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
            Text(sub, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        state.sleepTimer?.let { timer ->
            Row(
                Modifier
                    .height(44.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                    .clip(CircleShape)
                    .clickable(onClickLabel = "Schlaf-Timer ändern", onClick = onSleepTimer)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Bedtime, contentDescription = "Schlaf-Timer", tint = Color.White, modifier = Modifier.size(18.dp))
                Text(timer.shortText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.width(10.dp))
        }
        RoundIcon(if (casting) Icons.Outlined.CastConnected else Icons.Outlined.Cast, "Auf Fernseher streamen", onCast)
        Spacer(Modifier.width(10.dp))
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
        RoundIcon(Icons.Filled.SkipNext, "Nächste Folge", { vm.playNextNow(); touch() }, enabled = state.hasNext)
    }
}

@Composable
private fun BottomBar(state: PlayerUiState, vm: PlayerViewModel, touch: () -> Unit, onEpisodes: () -> Unit, onEditIntro: () -> Unit, modifier: Modifier) {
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
            Pill(if (state.customSkip != null || state.hasKnownIntro || state.introLength != null) "Intro bearbeiten" else "Intro festlegen", onEditIntro)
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

@Composable
private fun GestureIndicator(feedback: GestureFeedback, modifier: Modifier) {
    val (icon, text) = when (feedback) {
        is GestureFeedback.Seek ->
            (if (feedback.seconds > 0) Icons.Filled.FastForward else Icons.Filled.FastRewind) to
                (if (feedback.seconds > 0) "+${feedback.seconds} s" else "−${-feedback.seconds} s")
        is GestureFeedback.Brightness -> Icons.Filled.LightMode to "${Math.round(feedback.level * 100)} %"
        is GestureFeedback.Volume -> Icons.AutoMirrored.Filled.VolumeUp to "${Math.round(feedback.level * 100)} %"
    }
    Row(
        modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold)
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
private fun ErrorView(message: String, onRetry: () -> Unit, onOtherHoster: () -> Unit, modifier: Modifier, onReport: () -> Unit, onLogin: (() -> Unit)? = null) {
    Column(modifier.padding(horizontal = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, color = Color.White, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onLogin != null) TextButton(onClick = onLogin) { Text("Mit AniWorld-Konto anmelden", color = AniworldColors.Accent) }
            TextButton(onClick = onRetry) { Text("Erneut versuchen", color = AniworldColors.Accent) }
            TextButton(onClick = onOtherHoster) { Text("Anderen Hoster", color = AniworldColors.Accent) }
            TextButton(onClick = onReport) { Text("Melden", color = AniworldColors.TextSecondary) }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionsSheet(state: PlayerUiState, vm: PlayerViewModel, onSleepTimer: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AniworldColors.SurfaceHigh) {
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            item { SheetHeader("Schlaf-Timer") }
            item { SheetRow(state.sleepTimer?.longText?.let { "Läuft: $it" } ?: "Aus", selected = false, chevron = true, onClick = onSleepTimer) }
            if (state.hasDownload) {
                item { SheetHeader("Quelle") }
                item { SheetRow("Download abspielen", state.playsDownload) { vm.playFromDownload(true); onDismiss() } }
                item { SheetRow("Online streamen", !state.playsDownload) { vm.playFromDownload(false); onDismiss() } }
            }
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
private fun SleepTimerSheet(state: PlayerUiState, vm: PlayerViewModel, onDismiss: () -> Unit) {
    val standard = vm.standardSleepMode
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AniworldColors.SurfaceHigh) {
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            item { SheetHeader(state.sleepTimer?.let { "Schlaf-Timer · ${it.longText}" } ?: "Schlaf-Timer") }
            items(SleepTimer.choices(standard)) { mode ->
                SheetRow(if (mode == standard) "${mode.title} (Standard)" else mode.title, mode == state.sleepTimer?.mode) { vm.setSleepTimer(mode); onDismiss() }
            }
            if (state.sleepTimer != null) item { SheetRow("Ausschalten", false) { vm.setSleepTimer(null); onDismiss() } }
            item {
                Text(
                    "Danach pausiert die Wiedergabe, auch auf dem Fernseher. Gezählt wird nur, solange die Folge läuft. Den Standard änderst du " +
                        "in den Einstellungen unter „Wiedergabe & Intro“.",
                    color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodesSheet(state: PlayerUiState, onPick: (EpisodeRef) -> Unit, onDismiss: () -> Unit) {
    val library by LocalAppContainer.current.library.state.collectAsStateWithLifecycle()
    val index = state.seasonEpisodes.indexOfFirst { it.id == state.episode.id }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = index)
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AniworldColors.SurfaceHigh) {
        SheetHeader(if (state.episode.season == 0) "Filme" else "Staffel ${state.episode.season}")
        LazyColumn(state = listState, modifier = Modifier.padding(bottom = 24.dp)) {
            items(state.seasonEpisodes, key = { it.id }) { ep ->
                val title = ep.title.trim().ifEmpty { if (ep.season == 0) "Film ${ep.number}" else "Folge ${ep.number}" }
                SheetRow("${ep.number}. $title", ep.id == state.episode.id, enabled = !ep.isUpcoming, watched = library.progress(ep)?.watched == true) { onPick(ep) }
            }
        }
    }
}

@Composable
private fun SheetHeader(text: String) {
    Text(text, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp))
}

@Composable
private fun SheetRow(text: String, selected: Boolean, enabled: Boolean = true, watched: Boolean = false, chevron: Boolean = false, onClick: () -> Unit) {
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
        if (watched) Icon(Icons.Filled.CheckCircle, contentDescription = "Gesehen", tint = Color(0xFF43C46B), modifier = Modifier.padding(end = 10.dp).size(18.dp))
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Ausgewählt", tint = AniworldColors.Accent)
        if (chevron) Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = AniworldColors.TextSecondary)
    }
}

