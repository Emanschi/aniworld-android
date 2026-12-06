package io.github.emanschi.aniworldandroid.core.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Tages-Serie (wie bei Duolingo): Ein Tag zählt nur, wenn mindestens eine Folge ganz geschaut wurde. */
data class WatchStreak(
    /** Aufeinanderfolgende gezählte Tage bis heute (oder bis gestern, solange heute noch offen ist). */
    val current: Int = 0,
    val longest: Int = 0,
    /** Heute zählt schon. */
    val todayDone: Boolean = false,
    /** Die letzten 7 Tage, ältester zuerst, das letzte Element ist heute. */
    val lastSevenDays: List<StreakDay> = emptyList(),
) {
    /** Die Serie lebt, aber heute fehlt noch eine ganze Folge. */
    val atRisk: Boolean get() = current > 0 && !todayDone

    data class StreakDay(val date: LocalDate, val done: Boolean)

    companion object {
        /** Tage mit einer ganz geschauten Folge zählen nach dem Tag, an dem die Sitzung endete. */
        fun compute(sessions: List<WatchSession>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): WatchStreak {
            val days = sessions.filter { it.completed }.map { it.endedAt.atZone(zone).toLocalDate() }.toSet()
            val today = now.atZone(zone).toLocalDate()
            val todayDone = today in days

            var current = 0
            var cursor = if (todayDone) today else today.minusDays(1)
            while (cursor in days) {
                current++
                cursor = cursor.minusDays(1)
            }

            var best = 0
            var run = 0
            var previous: LocalDate? = null
            for (day in days.sorted()) {
                run = if (previous != null && previous.plusDays(1) == day) run + 1 else 1
                best = maxOf(best, run)
                previous = day
            }

            val week = (-6..0).map { offset ->
                val day = today.plusDays(offset.toLong())
                StreakDay(day, day in days)
            }
            return WatchStreak(current, maxOf(best, current), todayDone, week)
        }
    }
}
