package io.github.emanschi.aniworldandroid.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TrendingDown
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.core.stats.StatsPeriod
import io.github.emanschi.aniworldandroid.core.stats.TimeOfDay
import io.github.emanschi.aniworldandroid.core.stats.WatchStats
import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import io.github.emanschi.aniworldandroid.ui.LocalAppContainer
import io.github.emanschi.aniworldandroid.ui.components.BackBar
import io.github.emanschi.aniworldandroid.ui.components.SeriesCover
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppFont
import java.time.Instant
import java.time.Year
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Deutsche Formatierung für die Statistik (Gegenstück zu `StatsFormat`). */
object StatsFormat {
    fun duration(seconds: Double): String {
        val minutes = (seconds / 60).roundToInt()
        if (minutes < 1) return if (seconds > 0) "< 1 Min" else "0 Min"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m Min"
            m == 0 -> "$h Std"
            else -> "$h Std $m Min"
        }
    }

    fun hoursMinutes(seconds: Double): Pair<Int, Int> = (seconds / 60).roundToInt().let { it / 60 to it % 60 }

    fun percent(fraction: Double): String = "${(fraction * 100).roundToInt()} %"

    fun signedPercent(fraction: Double): String {
        val v = (fraction * 100).roundToInt()
        return when {
            v > 0 -> "+$v %"
            v < 0 -> "−${abs(v)} %"
            else -> "±0 %"
        }
    }

    fun decimal(value: Double): String = String.format(java.util.Locale.GERMANY, "%.1f", value)

    fun count(n: Int, singular: String, plural: String) = "$n ${if (n == 1) singular else plural}"

    fun recapTitle(period: StatsPeriod): String =
        period.monthName?.let { "Dein $it-Rückblick" } ?: "Dein Rückblick ${period.title}"
}

private val FlameGradient = Brush.verticalGradient(listOf(Color(0xFFFFC733), Color(0xFFFF6B1A), Color(0xFFEB332E)))
private val FlameOrange = Color(0xFFFF8A1F)

/** Täglicher Streak: ein Tag zählt, sobald eine Folge ganz geschaut wurde (Gegenstück zu `StreakCard`). */
@Composable
fun StreakCard(streak: WatchStreak, modifier: Modifier = Modifier) {
    val lit = streak.current > 0
    val headline = when (streak.current) {
        0 -> "Kein Streak"
        1 -> "1 Tag"
        else -> "${streak.current} Tage"
    }
    val message = when {
        streak.todayDone -> "Heute geschafft! Schau morgen wieder eine ganze Folge, um deinen Streak zu halten."
        streak.atRisk -> "Dein Streak ist in Gefahr: Schau heute noch eine ganze Folge."
        else -> "Schau eine ganze Folge, um einen neuen Streak zu starten."
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(AniworldColors.Surface, RoundedCornerShape(16.dp))
            .then(if (lit) Modifier.border(1.dp, FlameOrange.copy(alpha = 0.45f), RoundedCornerShape(16.dp)) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(
                Icons.Filled.LocalFireDepartment, contentDescription = null,
                tint = if (lit) FlameOrange else AniworldColors.TextTertiary, modifier = Modifier.size(56.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(headline, style = AppFont.display(28), color = Color.White)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = if (streak.atRisk) FlameOrange else AniworldColors.TextSecondary)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            streak.lastSevenDays.forEach { day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .background(if (day.done) FlameGradient else Brush.linearGradient(listOf(AniworldColors.SurfaceHigh, AniworldColors.SurfaceHigh)), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (day.done) Icon(Icons.Filled.LocalFireDepartment, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        WatchStats.WEEKDAY_SHORT_NAMES[day.date.dayOfWeek.value - 1],
                        style = AppFont.Caption,
                        color = if (day.date == java.time.LocalDate.now()) Color.White else AniworldColors.TextTertiary,
                    )
                }
            }
        }
        if (streak.longest > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.EmojiEvents, null, tint = AniworldColors.TextSecondary, modifier = Modifier.size(16.dp))
                Text(
                    "Längster Streak: ${StatsFormat.count(streak.longest, "Tag", "Tage")}",
                    style = AppFont.Caption, color = AniworldColors.TextSecondary,
                )
            }
        }
    }
}

/** Statistik-Ansicht (Gegenstück zu `StatsView`). */
@Composable
fun StatsScreen(onBack: () -> Unit) {
    val repo = LocalAppContainer.current.stats
    val version by repo.version.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    var period by remember { mutableStateOf<StatsPeriod>(StatsPeriod.monthContaining(Instant.now(), zone)) }
    var recap by remember { mutableStateOf<StatsPeriod?>(null) }
    val stats = remember(version, period) { repo.stats(period) }
    val streak = remember(version) { repo.streak() }
    val options = remember(version) { StatsPeriod.availableMonths(repo.firstSessionDate, Instant.now(), zone) }

    Column(Modifier.fillMaxSize()) {
        BackBar("Statistiken", onBack) {
            if (period.monthName != null && stats.hasData) {
                IconButton(onClick = { recap = period }) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = "Rückblick", tint = Color.White)
                }
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            PeriodPicker(period, options) { period = it }
            StreakCard(streak)
            if (stats.hasData) {
                HeroCard(stats)
                Tiles(stats)
                TopSeriesCard(stats)
                if (stats.topGenres.isNotEmpty()) ShareCard("Genres", Icons.Outlined.LocalOffer, stats.topGenres.take(5).map { it.name to it.share }, stats.topGenres.take(5).map { it.seconds })
                if (stats.languages.isNotEmpty()) ShareCard("Sprachen", Icons.Outlined.Language, stats.languages.map { it.name to it.share }, stats.languages.map { it.seconds })
                RhythmCard(stats)
                FunFactsCard(stats)
            } else {
                EmptyCard()
            }
        }
    }
    recap?.let { p -> RecapStory(p, repo.stats(p), onClose = { recap = null }) }
}

@Composable
private fun PeriodPicker(period: StatsPeriod, options: List<StatsPeriod.Month>, onSelect: (StatsPeriod) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val thisYear = StatsPeriod.Year(Year.now().value)
    val title = if (period is StatsPeriod.Year) "Dieses Jahr" else period.title
    Box {
        Row(
            Modifier
                .background(AniworldColors.AccentGradient, CircleShape)
                .clickable { open = true }
                .padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Filled.ArrowDropDown, null, tint = Color.White)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = AniworldColors.SurfaceHigh) {
            fun item(p: StatsPeriod, text: String) = @Composable {
                DropdownMenuItem(
                    text = { Text(text) },
                    leadingIcon = { if (p == period) Icon(Icons.Filled.Check, null) else Spacer(Modifier.size(24.dp)) },
                    onClick = { open = false; onSelect(p) },
                )
            }
            options.forEach { item(it, it.title)() }
            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            item(thisYear, "Dieses Jahr")()
            item(StatsPeriod.All, "Gesamt")()
        }
    }
}

@Composable
private fun EmptyCard() {
    Column(
        Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(16.dp)).padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.BarChart, null, tint = AniworldColors.Accent, modifier = Modifier.size(40.dp))
        Text("Noch keine Daten", color = Color.White, fontWeight = FontWeight.Bold)
        Text(
            "Sobald du Folgen anschaust, erscheinen hier deine Statistiken. Sehr kurze Ausschnitte unter 30 Sekunden zählen nicht.",
            color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun HeroCard(stats: WatchStats) {
    val (h, m) = StatsFormat.hoursMinutes(stats.totalSeconds)
    Column(
        Modifier.fillMaxWidth().background(AniworldColors.AccentGradient, RoundedCornerShape(22.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (h > 0) {
                Text("$h", style = AppFont.display(54), color = Color.White)
                Text("Std", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White, modifier = Modifier.padding(bottom = 10.dp, end = 6.dp))
            }
            Text("$m", style = AppFont.display(54), color = Color.White)
            Text("Min", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White, modifier = Modifier.padding(bottom = 10.dp))
        }
        Text("Sehzeit", color = Color.White.copy(alpha = 0.85f))
        stats.changeToPrevious?.let { change ->
            Row(
                Modifier.padding(top = 4.dp).background(Color.White.copy(alpha = 0.2f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(if (change >= 0) Icons.Outlined.TrendingUp else Icons.Outlined.TrendingDown, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text("${StatsFormat.signedPercent(change)} zum Vorzeitraum", color = Color.White, style = AppFont.Caption)
            }
        }
        stats.funComparison?.let { Text(it, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun Tiles(stats: WatchStats) {
    val tiles = listOf(
        Triple("Folgen", "${stats.episodeCount}", Icons.Outlined.PlayCircle),
        Triple("Serien", "${stats.seriesCount}", Icons.Outlined.VideoLibrary),
        Triple("Ø Verweildauer", StatsFormat.duration(stats.averageSessionSeconds), Icons.Outlined.HourglassEmpty),
        Triple("Folgen pro Tag", StatsFormat.decimal(stats.averageEpisodesPerActiveDay), Icons.Outlined.CalendarMonth),
        Triple("Aktive Tage", "${stats.activeDays}", Icons.Filled.LocalFireDepartment),
        Triple("Abschlussquote", StatsFormat.percent(stats.completionRate), Icons.Outlined.CheckCircle),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (title, value, icon) ->
                    Column(
                        Modifier.weight(1f).background(AniworldColors.Surface, RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(icon, null, tint = AniworldColors.Accent, modifier = Modifier.size(18.dp))
                        Text(value, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, maxLines = 1)
                        Text(title, color = AniworldColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(AniworldColors.Surface, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = AniworldColors.Accent, modifier = Modifier.size(20.dp))
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        content()
    }
}

@Composable
private fun TopSeriesCard(stats: WatchStats) {
    StatCard("Meistgeschaut", Icons.Outlined.EmojiEvents) {
        stats.topSeries.take(5).forEachIndexed { index, item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${index + 1}", color = AniworldColors.Accent, fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.width(20.dp))
                SeriesCover(
                    io.github.emanschi.aniworldandroid.core.SeriesSummary(item.slug, item.title, "", coverUrl = item.coverUrl),
                    Modifier.width(40.dp), cornerRadius = 6.dp,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${StatsFormat.duration(item.seconds)} · ${StatsFormat.count(item.episodes, "Folge", "Folgen")} · ${StatsFormat.percent(item.share)}",
                        color = AniworldColors.TextSecondary, style = AppFont.Caption,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareCard(title: String, icon: ImageVector, items: List<Pair<String, Double>>, seconds: List<Double>) {
    StatCard(title, icon) {
        items.forEachIndexed { i, (name, share) ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row {
                    Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${StatsFormat.percent(share)} · ${StatsFormat.duration(seconds[i])}", color = AniworldColors.TextSecondary, style = AppFont.Caption)
                }
                Bar(share.toFloat())
            }
        }
    }
}

@Composable
private fun Bar(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(8.dp).background(AniworldColors.SurfaceHigh, CircleShape)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().background(AniworldColors.AccentGradient, CircleShape))
    }
}

@Composable
private fun RhythmCard(stats: WatchStats) {
    StatCard("Rhythmus", Icons.Outlined.Schedule) {
        Text("Wochentage", color = AniworldColors.TextSecondary, style = AppFont.Caption)
        Columns(stats.weekdaySeconds, WatchStats.WEEKDAY_SHORT_NAMES, stats.mostActiveWeekday)
        Text("Tageszeit", color = AniworldColors.TextSecondary, style = AppFont.Caption)
        Columns(stats.timeOfDaySeconds, TimeOfDay.entries.map { it.title }, stats.mostActiveTimeOfDay?.ordinal)
    }
}

@Composable
private fun Columns(values: List<Double>, labels: List<String>, highlight: Int?) {
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight((v / max).toFloat().coerceIn(0.03f, 1f))
                            .background(
                                if (i == highlight) AniworldColors.AccentGradient else Brush.linearGradient(listOf(AniworldColors.SurfaceHigh, AniworldColors.SurfaceHigh)),
                                RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
                            ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(labels[i], color = if (i == highlight) Color.White else AniworldColors.TextTertiary, style = AppFont.Caption, maxLines = 1)
            }
        }
    }
}

/** Kurze Sätze zu Binge, Streak, Tageszeit usw. (wie `funFacts` unter iOS). */
fun funFacts(stats: WatchStats): List<String> = buildList {
    stats.longestBinge?.takeIf { it.episodes >= 2 }?.let {
        add("Dein längster Binge: ${it.episodes} Folgen am Stück (${StatsFormat.duration(it.seconds)}).")
    }
    if (stats.longestStreakDays >= 2) add("Längste Serie: ${stats.longestStreakDays} Tage in Folge geschaut.")
    val day = stats.mostActiveWeekdayName
    val tod = stats.mostActiveTimeOfDay
    if (day != null && tod != null) add("Dein aktivster Tag ist $day, meist schaust du ${tod.title.lowercase()}.")
    if (stats.skippedSeconds >= 60) add("Durch Überspringen von Intros und Outros hast du ${StatsFormat.duration(stats.skippedSeconds)} gespart.")
    if (stats.offlineShare > 0.01) add("${StatsFormat.percent(stats.offlineShare)} deiner Sehzeit kamen aus Downloads.")
    if (stats.newSeriesCount > 0) add("${StatsFormat.count(stats.newSeriesCount, "neue Serie", "neue Serien")} angefangen.")
}

@Composable
private fun FunFactsCard(stats: WatchStats) {
    val facts = funFacts(stats)
    if (facts.isEmpty()) return
    StatCard("Fun Facts", Icons.Outlined.AutoAwesome) {
        facts.forEach { fact ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 7.dp).size(7.dp).background(AniworldColors.AccentGradient, CircleShape))
                Text(fact, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
