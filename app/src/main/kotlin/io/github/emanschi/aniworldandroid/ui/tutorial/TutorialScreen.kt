package io.github.emanschi.aniworldandroid.ui.tutorial

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.emanschi.aniworldandroid.ui.components.AccentButton
import io.github.emanschi.aniworldandroid.ui.components.ProgressBar
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppBackground
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import io.github.emanschi.aniworldandroid.ui.theme.Metrics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Was in der Übungsserie angetippt wurde. Lebt nur so lange wie das Tutorial. */
private class Practice {
    var favorite by mutableStateOf(false)
    /** Fortschritt des Übungs-Downloads, null = nicht gestartet. */
    var download by mutableStateOf<Float?>(null)
    var refill by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var introSkipped by mutableStateOf(false)

    fun isDone(step: TutorialStep): Boolean = when (step) {
        TutorialStep.Favorite -> favorite
        TutorialStep.Download -> (download ?: 0f) >= 1f
        TutorialStep.Refill -> refill
        TutorialStep.Play -> playing
        TutorialStep.Intro -> introSkipped
    }
}

/** Einführung zum Mitmachen an einer erfundenen Serie. Nichts davon berührt Bibliothek, Downloads oder Netz. */
@Composable
fun TutorialScreen(pending: TutorialGate.Pending, onClose: () -> Unit) {
    val steps = pending.steps
    // −1 = Begrüßung, steps.size = Ende.
    var index by remember { mutableIntStateOf(-1) }
    val practice = remember { Practice() }
    BackHandler { if (index > 0 && index < steps.size) index-- else onClose() }
    // Fängt Tipps ab, damit die App dahinter nicht reagiert.
    AppBackground(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when {
                index < 0 -> Page(
                    if (pending.isFirstTime) Icons.Filled.WavingHand else Icons.Filled.AutoAwesome,
                    if (pending.isFirstTime) "Willkommen bei AniWorld" else "Neu in AniWorld",
                    if (pending.isFirstTime) {
                        "Probiere die wichtigsten Funktionen kurz an einer erfundenen Serie aus. Es dauert etwa eine Minute, und " +
                            "nichts davon landet in deinen Daten."
                    } else {
                        "Probiere die neuen Funktionen kurz an einer erfundenen Serie aus."
                    },
                    "Los geht’s", onClick = { index = 0 },
                )
                index >= steps.size -> Page(
                    Icons.Filled.Verified, "Geschafft!",
                    if (pending.isFirstTime) "So findest du dich zurecht:" else "Viel Spaß damit!", "Zur App", onClick = onClose,
                ) {
                    if (pending.isFirstTime) {
                        Column(
                            Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(Metrics.CardRadius)).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Hint(Icons.Filled.Home, "Start", "Weiterschauen, Downloads und Neues")
                            Hint(Icons.Filled.Search, "Suche", "Nach Titel, Genre oder A–Z")
                            Hint(Icons.Filled.Favorite, "Favoriten", "Mit Markierung bei neuen Folgen")
                            Hint(Icons.Filled.Settings, "Einstellungen", "Sprache, Synchronisierung und dieses Tutorial")
                        }
                    }
                }
                else -> BoxWithConstraints {
                    val coachWidth = minOf(maxWidth * 0.42f, 380.dp)
                    val step = steps[index]
                    if (maxWidth > maxHeight) {
                        Row {
                            Stage(step, practice, Modifier.weight(1f).fillMaxHeight())
                            Coach(steps, index, practice, Modifier.width(coachWidth).padding(top = 48.dp)) { index++ }
                        }
                    } else {
                        Column {
                            Stage(step, practice, Modifier.weight(1f).fillMaxWidth())
                            Coach(steps, index, practice, Modifier.fillMaxWidth()) { index++ }
                        }
                    }
                }
            }
            if (index < steps.size) {
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 8.dp)) {
                    Text("Überspringen", color = AniworldColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun Page(icon: ImageVector, title: String, text: String, button: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 480.dp)
                .padding(horizontal = Metrics.ScreenPadding).padding(top = 72.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(icon, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(64.dp))
            Text(title, style = AppFont.display(28), color = Color.White, textAlign = TextAlign.Center)
            Text(text, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            content()
        }
        AccentButton(button, onClick, Modifier.widthIn(max = 440.dp).padding(horizontal = Metrics.ScreenPadding, vertical = 16.dp), fillWidth = true)
    }
}

@Composable
private fun Hint(icon: ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, contentDescription = null, tint = AniworldColors.Accent, modifier = Modifier.size(24.dp))
        Column {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(text, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Stage(step: TutorialStep, practice: Practice, modifier: Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = Metrics.ScreenPadding).padding(top = 56.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.widthIn(max = 560.dp)) {
            // Nach „Abspielen“ öffnet sich gleich der Player, wie in der echten App.
            if (step == TutorialStep.Intro || (step == TutorialStep.Play && practice.playing)) PlayerPage(step, practice)
            else SeriesPage(step, practice)
        }
    }
}

/** Aufgabe unten bzw. rechts; „Weiter“ geht erst, wenn sie erledigt ist. */
@Composable
private fun Coach(steps: List<TutorialStep>, index: Int, practice: Practice, modifier: Modifier, onNext: () -> Unit) {
    val step = steps[index]
    val done = practice.isDone(step)
    Column(
        modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp)
            .background(AniworldColors.SurfaceHigh, RoundedCornerShape(22.dp)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            steps.indices.forEach { i ->
                val color = if (i <= index) AniworldColors.Accent else Color.White.copy(alpha = 0.18f)
                Box(Modifier.weight(1f).height(4.dp).background(color, CircleShape))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (done) Icon(Icons.Filled.CheckCircle, contentDescription = "Erledigt", tint = AniworldColors.Success)
            Text(step.title, style = AppFont.SectionTitle, color = Color.White)
        }
        Text(if (done) step.doneText else step.task, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
        AccentButton("Weiter", onNext, enabled = done, fillWidth = true)
    }
}

/** Weißer Ring um das Element, das gerade dran ist; nur dieses reagiert auf Tipps. */
@Composable
private fun Modifier.target(active: Boolean, radius: Dp): Modifier {
    if (!active) return this
    val alpha by rememberInfiniteTransition(label = "target")
        .animateFloat(1f, 0.35f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    return border(3.dp, Color.White.copy(alpha = alpha), RoundedCornerShape(radius)).padding(5.dp)
}

@Composable
private fun SeriesPage(step: TutorialStep, practice: Practice) {
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(96.dp, 144.dp).background(
                    Brush.verticalGradient(listOf(Color(0xFF211F61), AniworldColors.Accent, AniworldColors.AccentPink)), RoundedCornerShape(14.dp),
                ),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.NightsStay, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp)) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Sternenreise", style = AppFont.display(24), color = Color.White)
                Text("Übungsserie, gibt es nicht wirklich", color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).target(step == TutorialStep.Play, 34.dp)) {
                AccentButton("Abspielen · S01E01", { if (step == TutorialStep.Play) practice.playing = true }, icon = Icons.Filled.PlayArrow, fillWidth = true)
            }
            Box(Modifier.target(step == TutorialStep.Favorite && !practice.favorite, 32.dp)) {
                IconButton(
                    onClick = { if (step == TutorialStep.Favorite) practice.favorite = true },
                    modifier = Modifier.size(50.dp).background(AniworldColors.SurfaceHigh, CircleShape),
                ) {
                    Icon(
                        if (practice.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Zu Favoriten hinzufügen",
                        tint = if (practice.favorite) AniworldColors.AccentPink else Color.White,
                    )
                }
            }
        }
        if (step == TutorialStep.Refill) {
            Box(Modifier.target(!practice.refill, 18.dp)) {
                Row(
                    Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(14.dp))
                        .clickable { practice.refill = !practice.refill }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.Autorenew, contentDescription = null, tint = AniworldColors.Accent)
                    Text("Automatisch nachladen", color = Color.White, modifier = Modifier.weight(1f))
                    Switch(
                        practice.refill, { practice.refill = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = AniworldColors.Accent, checkedThumbColor = Color.White),
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Der Aufbruch", "Ein fremder Mond", "Der Weg nach Hause").forEachIndexed { i, title ->
                Row(
                    Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(14.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(38.dp).background(AniworldColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val active = i == 0 && step == TutorialStep.Download
                    Box(Modifier.target(active && practice.download == null, 26.dp)) {
                        val progress = if (i == 0) practice.download else if (practice.refill) 1f else null
                        IconButton(
                            onClick = {
                                if (active && practice.download == null) scope.launch {
                                    for (part in 0..10) {
                                        practice.download = part / 10f
                                        delay(120)
                                    }
                                }
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            when {
                                progress == null -> Icon(Icons.Outlined.Download, contentDescription = "Herunterladen", tint = AniworldColors.TextSecondary)
                                progress >= 1f -> Icon(Icons.Filled.DownloadDone, contentDescription = "Heruntergeladen", tint = AniworldColors.Accent)
                                else -> CircularProgressIndicator({ progress }, Modifier.size(24.dp), color = AniworldColors.Accent, strokeWidth = 2.5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerPage(step: TutorialStep, practice: Practice) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 10f)
            .background(Brush.verticalGradient(listOf(Color.Black, Color(0xFF1A144D))), RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp)),
    ) {
        Icon(
            if (practice.introSkipped) Icons.Filled.Public else Icons.Filled.NightsStay, contentDescription = null,
            tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.Center).size(64.dp),
        )
        Text("Sternenreise · S01E01", color = Color.White, style = AppFont.Caption, modifier = Modifier.align(Alignment.TopStart).padding(14.dp))
        Column(Modifier.align(Alignment.BottomEnd).padding(14.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step == TutorialStep.Intro && !practice.introSkipped) {
                Box(Modifier.target(true, 26.dp)) {
                    Row(
                        Modifier.background(Color.White, CircleShape).clickable { practice.introSkipped = true }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.FastForward, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Text("Intro überspringen", color = Color.Black, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            ProgressBar(if (practice.introSkipped) 0.12 else 0.03)
        }
    }
}
