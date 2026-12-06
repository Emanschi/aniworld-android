package io.github.emanschi.aniworldandroid.ui.stats

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.stats.StatsPeriod
import io.github.emanschi.aniworldandroid.core.stats.WatchStats
import io.github.emanschi.aniworldandroid.data.StatsRepository
import io.github.emanschi.aniworldandroid.ui.components.AccentButton
import io.github.emanschi.aniworldandroid.ui.components.SeriesCover
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import java.time.Instant
import java.time.ZoneId

/** Wann der Monatsrückblick auf der Startseite angeboten wird (Gegenstück zu `RecapPrompt`). */
object RecapPrompt {
    private fun key(period: StatsPeriod) = "stats.recapSeen.${period.id}"
    private fun prefs(context: Context) = context.getSharedPreferences("stats", Context.MODE_PRIVATE)

    /** In der ersten Woche eines Monats der Vormonat, wenn dort mindestens 10 Minuten geschaut wurden. */
    fun candidate(context: Context, repo: StatsRepository, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): StatsPeriod? {
        if (now.atZone(zone).dayOfMonth > 7) return null
        val previous = StatsPeriod.previousMonth(now, zone)
        if (prefs(context).getBoolean(key(previous), false)) return null
        val stats = repo.stats(previous, zone)
        if (!stats.hasData || stats.totalSeconds < 600) return null
        return previous
    }

    fun markSeen(context: Context, period: StatsPeriod) {
        prefs(context).edit().putBoolean(key(period), true).apply()
    }
}

/** Banner auf der Startseite: „Dein Oktober-Rückblick ist da“. */
@Composable
fun RecapBanner(period: StatsPeriod, onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(AniworldColors.AccentGradient, RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text("Dein ${period.monthName ?: period.title}-Rückblick ist da", color = Color.White, fontWeight = FontWeight.Bold)
            Text("Tippe, um zu sehen, was du geschaut hast.", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "Schließen", tint = Color.White) }
    }
}

private enum class RecapPage { Intro, Total, TopSeries, TopFive, Genres, Rhythm, Binge, Extras, Outro }

private val pageBackgrounds = listOf(
    listOf(Color(0xFF6A2BD9), Color(0xFFE0458F)),
    listOf(Color(0xFF1E3C9E), Color(0xFF6A2BD9)),
    listOf(Color(0xFFB8336A), Color(0xFF5B2A86)),
    listOf(Color(0xFF0F6E78), Color(0xFF26408B)),
    listOf(Color(0xFFD9622B), Color(0xFFB8336A)),
)

/** Monatsrückblick als Bildergeschichte (Gegenstück zu `RecapStoryView`): Tippen rechts weiter, links zurück. */
@Composable
fun RecapStory(period: StatsPeriod, stats: WatchStats, onClose: () -> Unit) {
    val pages = remember(stats) {
        buildList {
            add(RecapPage.Intro)
            add(RecapPage.Total)
            if (stats.topSeries.isNotEmpty()) add(RecapPage.TopSeries)
            if (stats.topSeries.size >= 2) add(RecapPage.TopFive)
            if (stats.topGenres.isNotEmpty()) add(RecapPage.Genres)
            if (stats.mostActiveWeekdayName != null) add(RecapPage.Rhythm)
            if ((stats.longestBinge?.episodes ?: 0) >= 2) add(RecapPage.Binge)
            add(RecapPage.Extras)
            add(RecapPage.Outro)
        }
    }
    var current by remember { mutableIntStateOf(0) }
    fun move(delta: Int) {
        val next = current + delta
        if (next >= pages.size) onClose() else current = next.coerceAtLeast(0)
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(pageBackgrounds[current % pageBackgrounds.size]))
                .pointerInput(pages.size) {
                    detectTapGestures { offset -> if (offset.x < size.width / 3f) move(-1) else move(1) }
                },
        ) {
            AnimatedContent(targetState = pages[current], transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "recap") { page ->
                Column(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 28.dp, end = 28.dp, top = 90.dp, bottom = 50.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    RecapPageContent(page, period, stats, onClose)
                }
            }
            Column(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    pages.indices.forEach { i ->
                        Box(Modifier.weight(1f).height(3.dp).background(Color.White.copy(alpha = if (i <= current) 0.95f else 0.3f), CircleShape))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(period.title, color = Color.White.copy(alpha = 0.85f), style = AppFont.Caption, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp).background(Color.White.copy(alpha = 0.2f), CircleShape)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Schließen", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Big(text: String, size: Int = 44) = Text(text, style = AppFont.display(size), color = Color.White, lineHeight = (size + 4).sp)

@Composable
private fun Body(text: String) = Text(text, color = Color.White.copy(alpha = 0.9f), fontSize = 19.sp, lineHeight = 26.sp)

@Composable
private fun Label(text: String) = Text(text.uppercase(), color = Color.White.copy(alpha = 0.75f), fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp)

@Composable
private fun RecapPageContent(page: RecapPage, period: StatsPeriod, stats: WatchStats, onClose: () -> Unit) {
    when (page) {
        RecapPage.Intro -> {
            Icon(Icons.Outlined.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(48.dp))
            Big(StatsFormat.recapTitle(period), size = 32)
            Body("Zeit für einen Blick zurück: Das hast du geschaut. Tippe, um weiterzugehen.")
        }
        RecapPage.Total -> {
            val (h, m) = StatsFormat.hoursMinutes(stats.totalSeconds)
            Body("Du hast insgesamt")
            Big(if (h > 0) "$h Std $m Min" else "$m Min")
            Body(
                "Anime geschaut – ${StatsFormat.count(stats.episodeCount, "Folge", "Folgen")} aus " +
                    "${StatsFormat.count(stats.seriesCount, "Serie", "Serien")}.",
            )
            stats.changeToPrevious?.let { Body("Das sind ${StatsFormat.signedPercent(it)} im Vergleich zum Vormonat.") }
            stats.funComparison?.let { Body(it) }
        }
        RecapPage.TopSeries -> {
            val top = stats.topSeries.first()
            Label("Deine Nummer 1")
            SeriesCover(SeriesSummary(top.slug, top.title, "", coverUrl = top.coverUrl), Modifier.width(150.dp), cornerRadius = 14.dp)
            Big(top.title)
            Body("${StatsFormat.duration(top.seconds)} – ${StatsFormat.percent(top.share)} deiner Sehzeit.")
        }
        RecapPage.TopFive -> {
            Label("Deine Top 5")
            stats.topSeries.take(5).forEachIndexed { i, item ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${i + 1}", style = AppFont.display(30), color = Color.White, modifier = Modifier.width(28.dp))
                    SeriesCover(SeriesSummary(item.slug, item.title, "", coverUrl = item.coverUrl), Modifier.width(46.dp), cornerRadius = 8.dp)
                    Column {
                        Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(StatsFormat.duration(item.seconds), color = Color.White.copy(alpha = 0.8f), style = AppFont.Caption)
                    }
                }
            }
        }
        RecapPage.Genres -> {
            val first = stats.topGenres.first()
            Label("Dein Lieblingsgenre")
            Big(first.name)
            Body("${StatsFormat.percent(first.share)} deiner Sehzeit.")
            stats.topGenres.drop(1).take(4).forEach {
                Text("${it.name} · ${StatsFormat.percent(it.share)}", color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp)
            }
        }
        RecapPage.Rhythm -> {
            Label("Dein Rhythmus")
            Big(stats.mostActiveWeekdayName.orEmpty())
            Body("war dein aktivster Wochentag.")
            stats.mostActiveTimeOfDay?.let { Body("Meistens schaust du ${it.title.lowercase()}.") }
            if (stats.longestStreakDays >= 2) Body("Dein längster Streak: ${stats.longestStreakDays} Tage in Folge.")
        }
        RecapPage.Binge -> {
            val binge = stats.longestBinge!!
            Label("Dein längster Binge")
            Big("${binge.episodes} Folgen")
            Body("am Stück – ${StatsFormat.duration(binge.seconds)} ohne lange Pause.")
        }
        RecapPage.Extras -> {
            Label("Noch mehr Zahlen")
            Body("Durchschnittlich bleibst du ${StatsFormat.duration(stats.averageSessionSeconds)} dran.")
            Body("Du hast ${StatsFormat.percent(stats.completionRate)} deiner Folgen bis zum Ende geschaut.")
            if (stats.skippedSeconds >= 60) Body("Intros und Outros überspringen hat dir ${StatsFormat.duration(stats.skippedSeconds)} gespart.")
            if (stats.newSeriesCount > 0) Body("${StatsFormat.count(stats.newSeriesCount, "neue Serie", "neue Serien")} angefangen.")
        }
        RecapPage.Outro -> {
            Icon(Icons.Outlined.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(48.dp))
            Big("Bis zum nächsten Rückblick!", size = 36)
            Body("Alle Zahlen findest du jederzeit unter „Statistiken“.")
            AccentButton("Fertig", onClick = onClose, fillWidth = true)
        }
    }
}
