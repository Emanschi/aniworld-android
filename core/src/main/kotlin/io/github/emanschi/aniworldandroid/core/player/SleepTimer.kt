package io.github.emanschi.aniworldandroid.core.player

import kotlin.math.ceil

/**
 * Hält die Wiedergabe nach einer Weile an (Gegenstück zu `SleepTimer` unter iOS). Es zählt nur Zeit, in der
 * wirklich etwas läuft: Eine Pause hält auch den Timer an, und ein alter stoppt nichts am nächsten Tag.
 */
data class SleepTimer(
    val mode: Mode,
    /** Verbleibende Spielzeit in Sekunden, `null` bei [Mode.EndOfEpisode]. */
    val remaining: Double? = (mode as? Mode.Minutes)?.let { it.minutes * 60.0 },
    private val lastTick: Double? = null,
) {
    sealed interface Mode {
        val title: String

        data object EndOfEpisode : Mode {
            override val title get() = "Nach dieser Folge"
        }

        data class Minutes(val minutes: Int) : Mode {
            override val title get() = "$minutes Minuten"
        }
    }

    /** @param uptime eine Uhr in Sekunden, die nur vorwärts läuft. */
    fun tick(isPlaying: Boolean, uptime: Double): SleepTimer {
        if (!isPlaying) return copy(lastTick = null)
        val step = lastTick?.let { uptime - it } ?: 0.0
        val left = if (remaining != null && step > 0 && step <= MAX_STEP) maxOf(0.0, remaining - step) else remaining
        return copy(remaining = left, lastTick = uptime)
    }

    val isUp: Boolean get() = remaining == 0.0

    /** In den letzten Sekunden wird der Ton leiser. */
    val volume: Float get() = if (remaining == null || remaining >= FADE) 1f else (remaining / FADE).toFloat()

    /** Für den Knopf: „24 Min.“ oder „Folge“. */
    val shortText: String get() = remaining?.let { "${maxOf(1, ceil(it / 60).toInt())} Min." } ?: "Folge"
    val longText: String get() = if (mode == Mode.EndOfEpisode) "bis zum Ende der Folge" else "noch $shortText"

    companion object {
        /** Was als Standard wählbar ist, 0 = nach der Folge. */
        val STANDARD_MINUTES = listOf(0, 5, 10, 15, 20, 25, 30, 45, 60, 75, 90, 120, 180)
        private const val FADE = 8.0

        /** Getickt wird zweimal pro Sekunde; eine längere Lücke war keine Wiedergabe (Laden, App eingefroren). */
        private const val MAX_STEP = 3.0

        fun mode(minutes: Int): Mode = if (minutes > 0) Mode.Minutes(minutes) else Mode.EndOfEpisode

        /** Die Auswahl im Player, der Standard des Nutzers zuerst. */
        fun choices(standard: Mode): List<Mode> =
            (listOf(standard, Mode.EndOfEpisode) + listOf(15, 30, 45, 60).map(Mode::Minutes)).distinct()
    }
}
