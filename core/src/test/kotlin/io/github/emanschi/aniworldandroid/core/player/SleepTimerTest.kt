package io.github.emanschi.aniworldandroid.core.player

import io.github.emanschi.aniworldandroid.core.player.SleepTimer.Mode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SleepTimerTest {
    /** Spielt [seconds] in halben Sekunden ab; gibt den Timer und den Zeitpunkt des Auslösens zurück. */
    private fun play(timer: SleepTimer, from: Double, seconds: Int): Pair<SleepTimer, Double?> {
        var t = timer
        for (i in 0..seconds * 2) {
            t = t.tick(true, from + i / 2.0)
            if (t.isUp) return t to from + i / 2.0
        }
        return t to null
    }

    @Test
    fun `löst nach der gespielten Zeit aus`() {
        val (almost, early) = play(SleepTimer(Mode.Minutes(15)), 100.0, 899)
        assertNull(early)
        assertEquals("1 Min.", almost.shortText)
        assertTrue(almost.volume < 0.2f)
        val (done, at) = play(almost, 999.0, 5)
        assertEquals(1000.0, at)
        assertEquals(0f, done.volume)
    }

    @Test
    fun `Standard steht vorn und nicht doppelt`() {
        assertEquals(
            listOf(Mode.Minutes(30), Mode.EndOfEpisode, Mode.Minutes(15), Mode.Minutes(45), Mode.Minutes(60)),
            SleepTimer.choices(SleepTimer.mode(30)),
        )
        assertEquals(6, SleepTimer.choices(SleepTimer.mode(90)).size)
        assertEquals(Mode.EndOfEpisode, SleepTimer.choices(SleepTimer.mode(0)).first())
    }

    @Test
    fun `Pausen und Lücken zählen nicht`() {
        var t = play(SleepTimer(Mode.Minutes(15)), 0.0, 600).first
        t = t.tick(false, 601.0)
        // Am nächsten Tag sind noch fünf Minuten übrig.
        val (next, fired) = play(t, 90_000.0, 299)
        assertNull(fired)
        t = next.tick(true, 99_999.0)
        assertFalse(t.isUp)
        assertEquals(1.0, t.remaining)
        assertEquals(1f, SleepTimer(Mode.Minutes(30)).volume)
    }

    @Test
    fun `nach der Folge löst nie über die Zeit aus`() {
        val (t, fired) = play(SleepTimer(Mode.EndOfEpisode), 0.0, 10_000)
        assertNull(fired)
        assertEquals("Folge", t.shortText)
        assertEquals(1f, t.volume)
    }
}
