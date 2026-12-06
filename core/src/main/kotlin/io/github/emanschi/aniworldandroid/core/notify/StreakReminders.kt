package io.github.emanschi.aniworldandroid.core.notify

import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import java.time.Instant
import java.time.ZoneId

/** Plant Streak-Erinnerungen für heute und die nächsten zwei Tage (Gegenstück zu `StreakReminderScheduler.plan`). */
object StreakReminders {
    data class Reminder(val id: String, val at: Instant, val title: String, val body: String)

    /** „Letzte Chance“, wenn der Streak am Abend noch offen ist (22:30 Uhr). */
    const val LAST_CHANCE_MINUTES = 22 * 60 + 30
    private const val DAYS_AHEAD = 2L

    /** Welche Erinnerungen ab [now] anstehen. Tage, die schon zählen, bekommen keine. */
    fun plan(streak: WatchStreak, now: Instant, reminderMinutes: Int, zone: ZoneId): List<Reminder> {
        val today = now.atZone(zone).toLocalDate()
        val result = mutableListOf<Reminder>()
        for (offset in 0..DAYS_AHEAD) {
            val day = today.plusDays(offset)
            // Länge des Streaks, der an diesem Tag auf dem Spiel steht (0 = keiner mehr).
            val alive = when (offset) {
                0L -> if (streak.todayDone) continue else streak.current
                1L -> if (streak.todayDone) streak.current else 0
                else -> 0
            }
            fun at(minutes: Int): Instant = day.atTime(minutes / 60, minutes % 60).atZone(zone).toInstant()
            val main = at(reminderMinutes)
            if (main.isAfter(now)) {
                result += if (alive > 0) {
                    Reminder(
                        "$offset.main", main, "🔥 Dein Streak wartet",
                        "$alive ${if (alive == 1) "Tag" else "Tage"} am Stück – schau heute eine ganze Folge, damit er weiterläuft.",
                    )
                } else {
                    Reminder("$offset.main", main, "Zeit für eine Folge?", "Schau heute eine ganze Folge und starte einen neuen Streak.")
                }
            }
            val last = at(LAST_CHANCE_MINUTES)
            if (alive > 0 && reminderMinutes < LAST_CHANCE_MINUTES && last.isAfter(now)) {
                result += Reminder(
                    "$offset.last", last, "⏰ Letzte Chance für deinen Streak",
                    "Nur noch bis Mitternacht: Eine Folge rettet deinen $alive-Tage-Streak.",
                )
            }
        }
        return result
    }
}
