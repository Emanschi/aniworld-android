package io.github.emanschi.aniworldandroid.ui

import java.time.Instant
import java.util.Locale
import kotlin.math.ceil

/** Anzeige-Formate (Gegenstück zu `Format` und `PlayerFormat` unter iOS). */
object Format {
    /** „1:02:03“ bzw. „2:03“. */
    fun time(seconds: Double): String {
        if (!seconds.isFinite() || seconds < 0) return "0:00"
        val total = seconds.toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** „850 MB“ bzw. „1,2 GB“ */
    fun bytes(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.GERMANY, "%.1f GB", bytes / 1e9)
        bytes >= 1_000_000 -> "${Math.round(bytes / 1e6)} MB"
        else -> "${Math.round(bytes / 1e3)} KB"
    }

    /** „noch 12 Min.“, leer ohne Restzeit. */
    fun remaining(seconds: Double): String {
        if (seconds <= 0) return ""
        return "noch ${maxOf(ceil(seconds / 60).toInt(), 1)} Min."
    }

    /** „gerade eben“, „vor 5 Min.“, „gestern“ … */
    fun relative(instant: Instant, now: Instant = Instant.now()): String {
        val minutes = (now.toEpochMilli() - instant.toEpochMilli()) / 60_000
        if (minutes < 1) return "gerade eben"
        if (minutes < 60) return "vor $minutes Min."
        val hours = minutes / 60
        if (hours < 24) return "vor $hours Std."
        val zone = java.time.ZoneId.systemDefault()
        val days = java.time.temporal.ChronoUnit.DAYS.between(instant.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())
        return when {
            days <= 1 -> "gestern"
            days < 7 -> "vor $days Tagen"
            days < 14 -> "vor 1 Woche"
            days < 31 -> "vor ${days / 7} Wochen"
            else -> java.time.format.DateTimeFormatter.ofPattern("d. MMM yyyy", java.util.Locale.GERMAN).format(instant.atZone(zone))
        }
    }
}
