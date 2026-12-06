package io.github.emanschi.aniworldandroid.ui

import android.text.format.DateUtils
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

    /** „noch 12 Min.“, leer ohne Restzeit. */
    fun remaining(seconds: Double): String {
        if (seconds <= 0) return ""
        return "noch ${maxOf(ceil(seconds / 60).toInt(), 1)} Min."
    }

    /** „gerade eben“, „vor 5 Min.“, „gestern“ … */
    fun relative(instant: Instant, now: Instant = Instant.now()): String {
        if (now.toEpochMilli() - instant.toEpochMilli() < 60_000) return "gerade eben"
        return DateUtils.getRelativeTimeSpanString(
            instant.toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }
}
