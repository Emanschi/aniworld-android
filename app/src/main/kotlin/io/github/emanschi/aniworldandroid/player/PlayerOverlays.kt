package io.github.emanschi.aniworldandroid.player

import io.github.emanschi.aniworldandroid.core.library.IntroLength
import io.github.emanschi.aniworldandroid.data.StreamQuality
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emanschi.aniworldandroid.core.player.SkipLogic
import io.github.emanschi.aniworldandroid.ui.Format
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors

/** „Intro überspringen“ unten rechts, auch bei ausgeblendeter Bedienung. */
@Composable
fun SkipPillButton(pill: SkipPill, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(pill.title, color = Color.White, fontWeight = FontWeight.SemiBold)
        Icon(Icons.Filled.FastForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/** Kurzes Banner, wenn eine ganz geschaute Folge den Streak startet oder verlängert. */
@Composable
fun StreakCelebrationBanner(days: Int, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(AniworldColors.SurfaceHigh.copy(alpha = 0.95f), RoundedCornerShape(18.dp))
            .border(1.dp, Color(0xFFFF8A1F).copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, tint = Color(0xFFFF8A1F), modifier = Modifier.size(30.dp))
        Column {
            Text(if (days <= 1) "Streak gestartet!" else "Streak verlängert!", color = Color.White, fontWeight = FontWeight.Bold)
            Text(
                if (days <= 1) "Tag 1 – schau morgen wieder eine Folge." else "$days Tage am Stück. Weiter so!",
                color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Karte „Kein Intro hinterlegt“. */
@Composable
fun IntroPromptCard(onSet: () -> Unit, onDismiss: () -> Unit, onMute: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(300.dp)
            .background(AniworldColors.SurfaceHigh.copy(alpha = 0.95f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kein Intro hinterlegt", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Schließen", tint = AniworldColors.TextSecondary)
            }
        }
        Text(
            "Intro festlegen",
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .background(AniworldColors.Accent, RoundedCornerShape(10.dp))
                .clickable(onClick = onSet)
                .padding(vertical = 10.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Text(
            "Für diese Serie nicht mehr fragen",
            color = AniworldColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clickable(onClick = onMute).padding(vertical = 4.dp),
        )
    }
}

/** „Als Nächstes“: gegen Ende zum Antippen, nach dem Ende mit Countdown. */
@Composable
fun NextUpCard(state: PlayerUiState, onDismiss: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val seconds = state.countdown
    val next = state.nextEpisode
    // Der Ring läuft von voll nach leer; „voll“ ist der erste angezeigte Wert.
    val total = remember(seconds == null) { maxOf(seconds ?: 1, 1) }
    Column(
        modifier
            .width(320.dp)
            .background(AniworldColors.SurfaceHigh.copy(alpha = 0.95f), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (seconds != null) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { seconds / total.toFloat() },
                        color = AniworldColors.Accent,
                        trackColor = Color.White.copy(alpha = 0.15f),
                        modifier = Modifier.size(40.dp),
                    )
                    Text("$seconds", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f)) {
                Text("Als Nächstes", color = AniworldColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                if (next != null) {
                    val title = next.title.trim()
                    Text(
                        if (title.isEmpty()) next.code else "${next.code} · $title",
                        color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardButton(if (seconds != null) "Abbrechen" else "Ausblenden", AniworldColors.Surface, onDismiss, Modifier.weight(1f))
            CardButton("Abspielen", AniworldColors.Accent, onPlay, Modifier.weight(1f))
        }
    }
}

/** Hinweis beim Streamen ohne WLAN; bis zur Antwort steht die Wiedergabe. */
@Composable
fun MobileDataCard(
    state: PlayerUiState,
    quality: StreamQuality,
    onQuality: (StreamQuality) -> Unit,
    onContinue: () -> Unit,
    onNeverAsk: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Column(
        modifier
            .width(440.dp)
            .background(AniworldColors.SurfaceHigh, RoundedCornerShape(18.dp))
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Du schaust über mobile Daten", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        // Vor dem Laden ist die Länge noch unbekannt: mit einer üblichen Folge rechnen.
        val remaining = if (state.duration > 0) state.duration - state.position else 24 * 60.0
        Text(
            "Streaming verbraucht viel Datenvolumen. Diese Folge: ${StreamQuality.approx(quality.estimatedBytes(remaining))}.",
            color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
        )
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(AniworldColors.Surface, RoundedCornerShape(10.dp))
                    .clickable { menu = true }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Qualität", color = Color.White, modifier = Modifier.weight(1f))
                Text(quality.title, color = AniworldColors.Accent, fontWeight = FontWeight.SemiBold)
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = AniworldColors.SurfaceHigh) {
                StreamQuality.entries.forEach { q ->
                    DropdownMenuItem(
                        text = { Text("${q.title} · ${q.perHour}", color = if (q == quality) AniworldColors.Accent else Color.White) },
                        onClick = { onQuality(q); menu = false },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardButton("Später im WLAN laden", AniworldColors.Surface, onLater, Modifier.weight(1f))
            CardButton("Weiter schauen", AniworldColors.Accent, onContinue, Modifier.weight(1f))
        }
        Text(
            "Nicht mehr fragen",
            color = AniworldColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally).clickable(onClick = onNeverAsk).padding(8.dp),
        )
    }
}

@Composable
private fun CardButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier) {
    Text(
        text,
        color = Color.White,
        fontWeight = FontWeight.SemiBold,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier.background(color, RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
    )
}

/** Breite des Intro-Editors; die Bedienelemente des Players weichen um so viel aus. */
val INTRO_EDITOR_WIDTH = 340.dp

/** Seitliches Feld zum Festlegen der Intro-Zeiten bzw. der Intro-Dauer, während das Video weiterläuft. */
@Composable
fun IntroEditorPanel(vm: PlayerViewModel, state: PlayerUiState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val defaults = remember { vm.editorDefaults() }
    var introStart by remember { mutableStateOf(defaults[0]) }
    var introEnd by remember { mutableStateOf(defaults[1]) }
    var wholeSeason by remember { mutableStateOf(state.customSkip?.takeIf { it.hasIntro }?.let { it.episode == null } ?: true) }
    val introTouched = introStart != null || introEnd != null
    val error = if (introTouched) SkipLogic.validate(introStart, introEnd, null, null, state.duration) else null
    val canSave = introTouched && error == null

    Column(
        modifier
            .width(INTRO_EDITOR_WIDTH)
            .fillMaxHeight()
            .background(AniworldColors.Background.copy(alpha = 0.96f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Intro bearbeiten", color = Color.White, fontWeight = FontWeight.Bold)
                Text("${state.series.title} · ${state.episode.code}", color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Schließen", tint = Color.White) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!state.hasKnownIntro && state.customSkip == null) {
                Text(
                    "Für diese Folge ist noch kein Intro hinterlegt. Spiele bis zum Intro-Anfang und übernimm die Position.",
                    color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
            }
            TimeRow("Intro-Anfang", introStart, { introStart = it }, vm, state.duration)
            TimeRow("Intro-Ende", introEnd, { introEnd = it }, vm, state.duration)
            SectionLabel("GELTUNGSBEREICH")
            Row(Modifier.background(AniworldColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(3.dp)) {
                Segment("Ganze Staffel", wholeSeason, Modifier.weight(1f)) { wholeSeason = true }
                Segment("Nur diese Folge", !wholeSeason, Modifier.weight(1f)) { wholeSeason = false }
            }
            if (error != null) {
                Text(error, color = AniworldColors.AccentPink, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Speichern",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AniworldColors.Accent.copy(alpha = if (canSave) 1f else 0.35f), RoundedCornerShape(12.dp))
                    .clickable(enabled = canSave) {
                        vm.saveCustomSkip(wholeSeason, introStart ?: return@clickable, introEnd ?: return@clickable)
                        onClose()
                    }
                    .padding(vertical = 12.dp),
            )
            if (state.customSkip != null) {
                Text(
                    "Löschen",
                    color = AniworldColors.AccentPink,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AniworldColors.SurfaceHigh.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .clickable { vm.deleteCustomSkip(); onClose() }
                        .padding(vertical = 12.dp),
                )
            }
            IntroLengthCard(vm, state, onClose)
        }
    }
}

/** Nur die Länge des Intros, wenn es je Folge an einer anderen Stelle beginnt. */
@Composable
private fun IntroLengthCard(vm: PlayerViewModel, state: PlayerUiState, onClose: () -> Unit) {
    var seconds by remember { mutableIntStateOf(state.introSeconds) }
    var wholeSeries by remember { mutableStateOf(state.introLength?.let { it.episode == null } ?: true) }
    /** Stelle, an der das Messen begonnen hat. */
    var measureStart by remember { mutableStateOf<Double?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    fun change(by: Int) { seconds = (seconds + by).coerceIn(IntroLength.RANGE); note = null }

    SectionLabel("ODER NUR DIE INTRO-DAUER")
    Column(
        Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Beginnt das Intro immer woanders? Dann reicht die Länge: „Intro überspringen“ springt so weit vor.",
            color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Step("−10") { change(-10) }
            Step("−1") { change(-1) }
            Text(
                "$seconds s", color = AniworldColors.Accent, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f),
            )
            Step("+1") { change(1) }
            Step("+10") { change(10) }
        }
        val start = measureStart
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val running = start?.let { Math.round(maxOf(state.position - it, 0.0)) }
            CardButton(if (running == null) "Messen: Intro-Start" else "Intro-Ende ($running s)", AniworldColors.SurfaceHigh, {
                if (start == null) {
                    measureStart = vm.currentPosition()
                    note = "Tippe am Ende des Intros noch einmal."
                } else {
                    val measured = IntroLength.measured(start, vm.currentPosition())
                    measureStart = null
                    if (measured != null) seconds = measured
                    note = if (measured != null) "Gemessen: $measured s" else "Das passt nicht: Ein Intro dauert ${IntroLength.RANGE.first} bis ${IntroLength.RANGE.last} Sekunden."
                }
            }, Modifier.weight(1f))
            if (start != null) CardButton("Abbrechen", AniworldColors.SurfaceHigh, { measureStart = null; note = null }, Modifier.weight(0.7f))
        }
        note?.let { Text(it, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.background(AniworldColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(3.dp)) {
            Segment("Ganze Serie", wholeSeries, Modifier.weight(1f)) { wholeSeries = true }
            Segment("Nur diese Folge", !wholeSeries, Modifier.weight(1f)) { wholeSeries = false }
        }
        CardButton("Dauer speichern", AniworldColors.Accent, { vm.saveIntroLength(seconds, wholeSeries); onClose() }, Modifier.fillMaxWidth())
        if (state.introLength != null) {
            CardButton("Zurücksetzen", AniworldColors.SurfaceHigh, { vm.removeIntroLength(); onClose() }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, color = AniworldColors.TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun Segment(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        text,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier
            .background(if (selected) AniworldColors.Accent else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    )
}

/** Eine Zeit mit −5/−1, „Aktuelle Position“ und +1/+5. */
@Composable
private fun TimeRow(title: String, value: Double?, onChange: (Double?) -> Unit, vm: PlayerViewModel, duration: Double) {
    fun clamp(v: Double) = if (duration > 0) v.coerceIn(0.0, duration) else maxOf(v, 0.0)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(value?.let { Format.time(it) } ?: "–", color = AniworldColors.Accent, fontWeight = FontWeight.Bold)
            if (value != null) {
                IconButton(onClick = { onChange(null) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Entfernen", tint = AniworldColors.TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Step("−5") { onChange(clamp((value ?: vm.currentPosition()) - 5)) }
            Step("−1") { onChange(clamp((value ?: vm.currentPosition()) - 1)) }
            Text(
                "Aktuelle Position",
                color = Color.White,
                fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .background(AniworldColors.SurfaceHigh, RoundedCornerShape(8.dp))
                    .clickable { onChange(clamp(vm.currentPosition())) }
                    .padding(vertical = 8.dp),
            )
            Step("+1") { onChange(clamp((value ?: vm.currentPosition()) + 1)) }
            Step("+5") { onChange(clamp((value ?: vm.currentPosition()) + 5)) }
        }
    }
}

@Composable
private fun Step(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = Color.White,
        fontSize = 12.sp,
        modifier = Modifier
            .background(AniworldColors.SurfaceHigh, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
    )
}
