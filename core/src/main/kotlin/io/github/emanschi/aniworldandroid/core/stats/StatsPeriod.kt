package io.github.emanschi.aniworldandroid.core.stats

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Ein wählbarer Zeitraum der Statistik-Ansicht (Gegenstück zu `StatsPeriod` unter iOS). */
sealed interface StatsPeriod {
    data class Month(val year: Int, val month: Int) : StatsPeriod
    data class Year(val year: Int) : StatsPeriod
    data object All : StatsPeriod

    val id: String
        get() = when (this) {
            is Month -> "m-$year-$month"
            is Year -> "y-$year"
            All -> "all"
        }

    val title: String
        get() = when (this) {
            is Month -> "${monthLabel(month)} $year"
            is Year -> year.toString()
            All -> "Gesamt"
        }

    /** Nur der Monatsname („Oktober“). */
    val monthName: String? get() = (this as? Month)?.let { monthLabel(it.month) }

    fun interval(zone: ZoneId): StatsInterval = when (this) {
        is Month -> monthStart(this).let { StatsInterval(it.instant(zone), it.plusMonths(1).instant(zone)) }
        is Year -> LocalDate.of(year, 1, 1).let { StatsInterval(it.instant(zone), it.plusYears(1).instant(zone)) }
        All -> StatsInterval.ALL
    }

    fun previousInterval(zone: ZoneId): StatsInterval? = when (this) {
        is Month -> monthStart(this).let { StatsInterval(it.minusMonths(1).instant(zone), it.instant(zone)) }
        is Year -> LocalDate.of(year, 1, 1).let { StatsInterval(it.minusYears(1).instant(zone), it.instant(zone)) }
        All -> null
    }

    companion object {
        val MONTH_NAMES = listOf(
            "Januar", "Februar", "März", "April", "Mai", "Juni", "Juli",
            "August", "September", "Oktober", "November", "Dezember",
        )

        private fun monthLabel(month: Int) = MONTH_NAMES[month.coerceIn(1, 12) - 1]

        /** Erster Tag des Monats; ungültige Monate (außerhalb 1…12) werden wie unter iOS übertragen. */
        private fun monthStart(m: Month): LocalDate =
            LocalDate.of(m.year, 1, 1).plusMonths((m.month - 1).toLong())

        private fun LocalDate.instant(zone: ZoneId): Instant = atStartOfDay(zone).toInstant()

        fun monthContaining(instant: Instant, zone: ZoneId): Month {
            val ym = YearMonth.from(instant.atZone(zone))
            return Month(ym.year, ym.monthValue)
        }

        /** Der Monat vor dem Monat von `instant`. */
        fun previousMonth(instant: Instant, zone: ZoneId): Month {
            val ym = YearMonth.from(instant.atZone(zone)).minusMonths(1)
            return Month(ym.year, ym.monthValue)
        }

        /** Monate von `now` zurück bis zu den ersten Daten (neueste zuerst, höchstens `limit`). */
        fun availableMonths(firstDate: Instant?, now: Instant, zone: ZoneId, limit: Int = 25): List<Month> {
            val result = mutableListOf(monthContaining(now, zone))
            if (firstDate == null) return result
            val first = YearMonth.from(firstDate.atZone(zone))
            var cursor = YearMonth.from(now.atZone(zone))
            while (result.size < limit && cursor > first) {
                cursor = cursor.minusMonths(1)
                result += Month(cursor.year, cursor.monthValue)
            }
            return result
        }
    }
}
