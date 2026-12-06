package io.github.emanschi.aniworldandroid.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import io.github.emanschi.aniworldandroid.AniworldApplication
import io.github.emanschi.aniworldandroid.R
import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import io.github.emanschi.aniworldandroid.core.widget.WidgetData
import io.github.emanschi.aniworldandroid.core.widget.WidgetFormat
import io.github.emanschi.aniworldandroid.widget.WidgetTheme.color
import io.github.emanschi.aniworldandroid.widget.WidgetTheme.text
import java.time.LocalDate

private val SMALL = DpSize(110.dp, 110.dp)
private val MEDIUM = DpSize(250.dp, 110.dp)
private val LARGE = DpSize(250.dp, 250.dp)

private fun Context.widgetData(): WidgetData = WidgetUpdater.data((applicationContext as AniworldApplication).container)

/** Rahmen aller Widgets: Verlauf, Abstand, Tipp öffnet [onClick]. */
@Composable
private fun WidgetFrame(onClick: android.content.Intent, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize()
            .background(ImageProvider(R.drawable.widget_background))
            .cornerRadius(24.dp)
            .padding(14.dp)
            .clickable(actionStartActivity(onClick)),
    ) { content() }
}

@Composable
private fun Header(title: String) {
    Text(title.uppercase(), style = text(11.sp, WidgetTheme.Accent, bold = true), maxLines = 1)
}

@Composable
private fun Hint(text: String) {
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = TextStyle(color = color(WidgetTheme.TextSecondary), fontSize = 13.sp, textAlign = TextAlign.Center))
    }
}

// ---- Weiterschauen ----

class ContinueWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = context.widgetData()
        val covers = data.continueWatching.associate { it.entry.series.slug to WidgetUpdater.cover(context, it.entry.series.coverUrl) }
        provideContent { ContinueContent(data, covers) }
    }
}

class ContinueWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ContinueWidget()
}

@Composable
private fun Cover(item: WidgetData.ContinueItem, bitmap: Bitmap?, modifier: GlanceModifier) {
    if (bitmap != null) {
        Image(ImageProvider(bitmap), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.cornerRadius(10.dp))
    } else {
        Box(modifier.background(color(WidgetTheme.Accent.copy(alpha = 0.35f))).cornerRadius(10.dp), contentAlignment = Alignment.Center) {
            Text(WidgetFormat.initials(item.title), style = text(16.sp, bold = true))
        }
    }
}

@Composable
private fun ContinueContent(data: WidgetData, covers: Map<String, Bitmap?>) {
    val context = LocalContext.current
    val size = LocalSize.current
    val items = data.continueWatching
    WidgetFrame(WidgetUpdater.openApp(context)) {
        if (items.isEmpty()) {
            Hint("Noch nichts angefangen. Öffne AniWorld und starte eine Folge.")
            return@WidgetFrame
        }
        if (size.width < MEDIUM.width) {
            val top = items.first()
            Column(GlanceModifier.fillMaxSize().clickable(actionStartActivity(WidgetUpdater.openSeries(context, top.entry.series)))) {
                Cover(top, covers[top.entry.series.slug], GlanceModifier.fillMaxWidth().defaultWeight())
                Spacer(GlanceModifier.height(6.dp))
                Text(top.title, style = text(13.sp, bold = true), maxLines = 1)
                Text(top.episodeText, style = WidgetTheme.caption, maxLines = 1)
            }
            return@WidgetFrame
        }
        val count = minOf(items.size, if (size.height >= LARGE.height) 4 else 2)
        // Cover im Seitenverhältnis 2:3, so hoch wie eine Zeile (höchstens 120 dp).
        val rowHeight = (size.height.value - 28 - 26 - 8 * (count - 1)) / count
        val coverHeight = rowHeight.coerceIn(32f, 120f)
        Column(GlanceModifier.fillMaxSize()) {
            Header("Weiterschauen")
            Spacer(GlanceModifier.height(8.dp))
            for ((index, item) in items.take(count).withIndex()) {
                if (index > 0) Spacer(GlanceModifier.height(8.dp))
                Row(
                    GlanceModifier.fillMaxWidth().defaultWeight()
                        .clickable(actionStartActivity(WidgetUpdater.openSeries(context, item.entry.series))),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(item, covers[item.entry.series.slug], GlanceModifier.width((coverHeight * 2 / 3).dp).height(coverHeight.dp))
                    Spacer(GlanceModifier.width(10.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Text(item.title, style = text(13.sp, bold = true), maxLines = 1)
                        val remaining = WidgetFormat.remaining(item.remainingSeconds)
                        Text(
                            if (remaining.isEmpty()) item.episodeText else "${item.episodeText} · $remaining",
                            style = WidgetTheme.caption, maxLines = 1,
                        )
                        if (!item.isNextEpisode && item.progress > 0) {
                            Spacer(GlanceModifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = item.progress.toFloat(),
                                modifier = GlanceModifier.fillMaxWidth().height(3.dp),
                                color = color(WidgetTheme.AccentPink),
                                backgroundColor = color(Color.White.copy(alpha = 0.15f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---- Statistik ----

class StatsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = context.widgetData()
        provideContent { StatsContent(data) }
    }
}

class StatsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatsWidget()
}

@Composable
private fun Metric(value: String, label: String, modifier: GlanceModifier = GlanceModifier) {
    Column(modifier) {
        Text(value, style = text(15.sp, bold = true), maxLines = 1)
        Text(label, style = WidgetTheme.caption, maxLines = 1)
    }
}

/** Balken Mo–So; heute hervorgehoben. */
@Composable
private fun BarChart(values: List<Double>, height: Int) {
    val max = maxOf(values.maxOrNull() ?: 0.0, 1.0)
    val today = LocalDate.now().dayOfWeek.value - 1
    Row(GlanceModifier.fillMaxWidth().height(height.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 0 until 7) {
            val v = values.getOrElse(i) { 0.0 }
            Column(GlanceModifier.defaultWeight().fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.Bottom) {
                val barHeight = maxOf(5, ((v / max) * (height - 18)).toInt())
                Box(
                    GlanceModifier.width(14.dp).height(barHeight.dp)
                        .background(ImageProvider(if (v > 0) R.drawable.widget_bar else R.drawable.widget_bar_empty)),
                ) {}
                Spacer(GlanceModifier.height(3.dp))
                Text(
                    WidgetFormat.weekdayInitials[i],
                    style = text(9.sp, if (i == today) Color.White else WidgetTheme.TextTertiary, bold = i == today),
                )
            }
        }
    }
}

@Composable
private fun StatsContent(data: WidgetData) {
    val context = LocalContext.current
    val size = LocalSize.current
    val week = data.week
    WidgetFrame(WidgetUpdater.openStats(context)) {
        when {
            size.width < MEDIUM.width -> Column(GlanceModifier.fillMaxSize()) {
                Header("Diese Woche")
                Spacer(GlanceModifier.defaultWeight())
                Text(WidgetFormat.duration(week.totalSeconds), style = text(20.sp, bold = true), maxLines = 1)
                Text("Sehzeit", style = WidgetTheme.caption)
                Spacer(GlanceModifier.height(8.dp))
                Metric("${week.completedEpisodes}", if (week.completedEpisodes == 1) "Folge geschaut" else "Folgen geschaut")
            }
            else -> Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(GlanceModifier.defaultWeight()) { Header("Diese Woche") }
                    Text(WidgetFormat.duration(week.totalSeconds), style = text(15.sp, bold = true))
                }
                Spacer(GlanceModifier.height(8.dp))
                BarChart(week.weekdaySeconds, when { size.height >= LARGE.height -> 110; size.height >= 180.dp -> 96; else -> 56 })
                Spacer(GlanceModifier.height(8.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    Metric("${week.completedEpisodes}", "Folgen", GlanceModifier.defaultWeight())
                    Metric("${week.seriesCount}", "Serien", GlanceModifier.defaultWeight())
                    week.topSeriesTitle?.let { Metric(it, "Top-Serie", GlanceModifier.defaultWeight()) }
                }
                if (size.height >= LARGE.height) {
                    Spacer(GlanceModifier.defaultWeight())
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(GlanceModifier.defaultWeight()) { Header("Dieser Monat") }
                        Text(WidgetFormat.duration(data.month.totalSeconds), style = text(15.sp, bold = true))
                    }
                    Spacer(GlanceModifier.height(4.dp))
                    Row(GlanceModifier.fillMaxWidth()) {
                        Metric("${data.month.completedEpisodes}", "Folgen", GlanceModifier.defaultWeight())
                        Metric("${data.month.seriesCount}", "Serien", GlanceModifier.defaultWeight())
                        data.month.topSeriesTitle?.let { Metric(it, "Top-Serie", GlanceModifier.defaultWeight()) }
                    }
                }
            }
        }
    }
}

// ---- Streak ----

class StreakWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = context.widgetData()
        provideContent { StreakContent(data.streak) }
    }
}

class StreakWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StreakWidget()
}

private fun status(s: WatchStreak): Pair<String, Color> = when {
    s.todayDone -> "Heute geschafft" to WidgetTheme.Success
    s.atRisk -> "Heute noch eine Folge schauen!" to WidgetTheme.AccentPink
    else -> "Starte deine Serie" to WidgetTheme.TextSecondary
}

@Composable
private fun StreakContent(s: WatchStreak) {
    val context = LocalContext.current
    val size = LocalSize.current
    val (statusText, statusColor) = status(s)
    WidgetFrame(WidgetUpdater.openApp(context)) {
        Column(GlanceModifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("🔥", style = TextStyle(fontSize = 26.sp))
                Spacer(GlanceModifier.width(6.dp))
                Text("${s.current}", style = text(34.sp, WidgetTheme.Flame, bold = true))
            }
            Text(if (s.current == 1) "Tag in Folge" else "Tage in Folge", style = WidgetTheme.caption)
            Spacer(GlanceModifier.defaultWeight())
            Text(statusText, style = text(12.sp, statusColor, bold = true), maxLines = 2)
            if (size.width >= MEDIUM.width) {
                Spacer(GlanceModifier.height(6.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    for (day in s.lastSevenDays) {
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                GlanceModifier.size(18.dp).cornerRadius(9.dp)
                                    .background(ImageProvider(if (day.done) R.drawable.widget_bar else R.drawable.widget_bar_empty)),
                            ) {}
                            Text(WidgetFormat.weekdayInitials[day.date.dayOfWeek.value - 1], style = text(9.sp, WidgetTheme.TextTertiary))
                        }
                    }
                }
                Spacer(GlanceModifier.height(4.dp))
                Text("Rekord: ${WidgetFormat.daysText(s.longest)}", style = WidgetTheme.caption)
            }
        }
    }
}
