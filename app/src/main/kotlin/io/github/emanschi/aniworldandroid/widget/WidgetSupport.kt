package io.github.emanschi.aniworldandroid.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import androidx.glance.color.ColorProvider
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.emanschi.aniworldandroid.AppContainer
import io.github.emanschi.aniworldandroid.MainActivity
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.stats.StatsPeriod
import io.github.emanschi.aniworldandroid.core.widget.WidgetData
import io.github.emanschi.aniworldandroid.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Farben und Schriften der Widgets (Gegenstück zu `WidgetTheme`). */
internal object WidgetTheme {
    val Accent = Color(0xFF9E5CFF)
    val AccentPink = Color(0xFFF5529E)
    val Success = Color(0xFF59D999)
    val Flame = Color(0xFFFF8C33)
    val TextSecondary = Color.White.copy(alpha = 0.62f)
    val TextTertiary = Color.White.copy(alpha = 0.40f)

    fun color(c: Color) = ColorProvider(c, c)

    fun text(size: TextUnit, color: Color = Color.White, bold: Boolean = false) =
        TextStyle(color = color(color), fontSize = size, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)

    val caption get() = text(11.sp, TextSecondary)
}

/** Liest die Widget-Daten direkt aus der App und hält die Widgets aktuell (Gegenstück zu `WidgetSnapshotWriter`). */
class WidgetUpdater(private val context: Context, private val container: AppContainer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @OptIn(FlowPreview::class)
    fun start() {
        combine(container.stats.version, container.library.state) { _, _ -> }
            .drop(1)
            .debounce(2_000)
            .onEach { updateAll() }
            .launchIn(scope)
    }

    fun requestUpdate() {
        scope.launch { updateAll() }
    }

    private suspend fun updateAll() {
        runCatching {
            ContinueWidget().updateAll(context)
            StatsWidget().updateAll(context)
            StreakWidget().updateAll(context)
        }
    }

    companion object {
        fun data(container: AppContainer, now: Instant = Instant.now()): WidgetData {
            val zone = ZoneId.systemDefault()
            return WidgetData.build(
                history = container.library.state.value.history,
                streak = container.stats.streak(now),
                week = container.stats.stats(WidgetData.weekInterval(now, zone), zone),
                month = container.stats.stats(StatsPeriod.monthContaining(now, zone), zone),
            )
        }

        /** Kleines Cover für das Widget (aus dem Bild-Zwischenspeicher, sonst geladen); `null` ohne Netz. */
        suspend fun cover(context: Context, url: String?): Bitmap? {
            if (url == null || SeriesSummary.isLegacyCover(url)) return null
            val request = ImageRequest.Builder(context).data(url).size(240, 360).allowHardware(false).build()
            val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
            return runCatching { result.image.toBitmap() }.getOrNull()
        }

        fun openApp(context: Context): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun openSeries(context: Context, series: SeriesSummary): Intent = openApp(context)
            .putExtra(Notifier.EXTRA_SLUG, series.slug)
            .putExtra(Notifier.EXTRA_TITLE, series.title)
            .putExtra(Notifier.EXTRA_URL, series.url)
            // Eigene Daten je Serie, sonst fasst Android die Intents der Einträge zusammen.
            .setData(android.net.Uri.parse("aniworld://series/${series.slug}"))

        fun openStats(context: Context): Intent = openApp(context).putExtra(EXTRA_OPEN, OPEN_STATS)

        const val EXTRA_OPEN = "widget.open"
        const val OPEN_STATS = "stats"
    }
}
