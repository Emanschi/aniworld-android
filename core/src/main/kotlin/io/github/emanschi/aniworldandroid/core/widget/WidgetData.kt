package io.github.emanschi.aniworldandroid.core.widget

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.core.stats.StatsInterval
import io.github.emanschi.aniworldandroid.core.stats.WatchStats
import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Daten für die Widgets (Gegenstück zu `WidgetSnapshot`). Unter Android liest das Widget sie direkt aus der App. */
data class WidgetData(
    val streak: WatchStreak = WatchStreak(),
    val week: Period = Period(),
    val month: Period = Period(),
    /** Die zuletzt geschauten Einträge aus „Weiterschauen“, neueste zuerst (höchstens 4). */
    val continueWatching: List<ContinueItem> = emptyList(),
) {
    data class Period(
        val totalSeconds: Double = 0.0,
        val completedEpisodes: Int = 0,
        val seriesCount: Int = 0,
        val topSeriesTitle: String? = null,
        /** Sehzeit pro Wochentag, Montag zuerst (7 Werte). */
        val weekdaySeconds: List<Double> = List(7) { 0.0 },
    )

    data class ContinueItem(
        val entry: WatchEntry,
        /** z. B. „S1 · F5“ oder „Film 2“. */
        val episodeLabel: String,
        /** 0…1 */
        val progress: Double,
        val remainingSeconds: Double,
        /** Die Folge ist zu Ende: das Widget zeigt „nach …“ statt Fortschritt. */
        val isNextEpisode: Boolean,
    ) {
        val title: String get() = entry.series.title
        val episodeText: String get() = if (isNextEpisode) "nach $episodeLabel" else episodeLabel
    }

    companion object {
        const val MAX_CONTINUE_ITEMS = 4

        fun build(history: List<WatchEntry>, streak: WatchStreak, week: WatchStats, month: WatchStats): WidgetData =
            WidgetData(
                streak = streak,
                week = period(week),
                month = period(month),
                continueWatching = history.sortedByDescending { it.updatedAt }.take(MAX_CONTINUE_ITEMS).map { entry ->
                    val finished = entry.isFinished
                    ContinueItem(
                        entry = entry,
                        episodeLabel = episodeLabel(entry.episode),
                        progress = if (finished) 0.0 else (entry.fraction * 100).roundToInt() / 100.0,
                        remainingSeconds = if (finished) 0.0 else ceil(entry.remaining / 60) * 60,
                        isNextEpisode = finished,
                    )
                },
            )

        private fun period(stats: WatchStats) = Period(
            totalSeconds = stats.totalSeconds,
            completedEpisodes = stats.completedEpisodeCount,
            seriesCount = stats.seriesCount,
            topSeriesTitle = stats.topSeries.firstOrNull()?.title,
            weekdaySeconds = stats.weekdaySeconds,
        )

        fun episodeLabel(episode: EpisodeRef): String =
            if (episode.season == 0) "Film ${episode.number}" else "S${episode.season} · F${episode.number}"

        /** Die laufende Woche ab Montag 0 Uhr. */
        fun weekInterval(now: Instant, zone: ZoneId): StatsInterval {
            val monday = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            return StatsInterval(monday.atStartOfDay(zone).toInstant(), monday.plusWeeks(1).atStartOfDay(zone).toInstant())
        }
    }
}

/** Texte der Widgets (Gegenstück zu `WidgetFormat`). */
object WidgetFormat {
    val weekdayInitials = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

    /** „3 Std. 20 Min.“, „45 Min.“, „0 Min.“ */
    fun duration(seconds: Double): String {
        val totalMinutes = (maxOf(0.0, seconds) / 60).roundToInt()
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) "$hours Std. $minutes Min." else "$minutes Min."
    }

    /** „noch 12 Min.“; leer, wenn nichts mehr übrig ist. */
    fun remaining(seconds: Double): String {
        if (seconds <= 0) return ""
        val minutes = maxOf(1, ceil(seconds / 60).toInt())
        return if (minutes >= 60) "noch ${minutes / 60} Std. ${minutes % 60} Min." else "noch $minutes Min."
    }

    fun daysText(n: Int) = if (n == 1) "1 Tag" else "$n Tage"

    fun initials(title: String): String =
        title.split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
}
