package io.github.emanschi.aniworldandroid.core.stats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/** Portiert aus `EpisodeWatchProgressTests` (iOS). */
class EpisodeWatchProgressTest {
    private val duration = 1400.0

    private fun EpisodeWatchProgress.play(start: Double, end: Double, rate: Double = 1.0) {
        tick(start, duration, 0.0, rate, true)
        var pos = start
        while (pos < end) {
            pos = minOf(pos + 0.5 * rate, end)
            tick(pos, duration, 0.5, rate, true)
        }
    }

    @Test
    fun jumpingToTheEndDoesNotCount() {
        val p = EpisodeWatchProgress()
        p.play(0.0, 40.0)
        p.play(1300.0, 1400.0)
        p.markEnded()
        assertFalse(p.isCompleted)
        assertEquals(140.0, p.playedSeconds, 1.0)
    }

    @Test
    fun watchingCountsAlsoFaster() {
        val p = EpisodeWatchProgress()
        p.play(0.0, 1200.0)
        assertFalse(p.isCompleted)
        p.play(1200.0, 1265.0)
        assertTrue(p.isCompleted)
        assertTrue(EpisodeWatchProgress().apply { play(0.0, 1300.0, rate = 2.0) }.isCompleted)
    }

    @Test
    fun skippedIntroAndSmallJumps() {
        val p = EpisodeWatchProgress()
        p.play(0.0, 60.0)
        p.noteSkipped(90.0)
        p.play(150.0, 700.0)
        p.play(900.0, 1300.0)
        assertTrue(p.isCompleted)
    }

    @Test
    fun repeatingAPartCountsOnce() {
        val p = EpisodeWatchProgress()
        repeat(10) { p.play(0.0, 120.0) }
        p.play(1300.0, 1400.0)
        assertEquals(220.0, p.playedSeconds, 1.0)
        assertFalse(p.isCompleted)
    }

    @Test
    fun castGapNeedsToMatchTheClock() {
        fun run(elapsed: Double) = EpisodeWatchProgress().apply {
            tick(10.0, duration, 0.0, 1.0, true, 3.0)
            tick(1300.0, duration, elapsed, 1.0, true, 3.0)
        }
        assertTrue(run(1291.0).isCompleted)
        assertFalse(run(30.0).isCompleted)
    }

    @Test
    fun firstHalfYesterday() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        fun session(id: String, hoursAgo: Long, seconds: Double, completed: Boolean = false, ep: Int = 1): WatchSession {
            val end = now.minusSeconds(hoursAgo * 3600)
            return WatchSession(
                id = id, seriesSlug = "a", seriesTitle = "A", season = 1, episode = ep, startedAt = end.minusSeconds(seconds.toLong()),
                endedAt = end, watchedSeconds = seconds, episodeDuration = duration, completed = completed,
            )
        }
        fun earlier(vararg s: WatchSession) = EpisodeWatchProgress.earlierSeconds(s.toList(), "a", 1, 1, now)
        val half = session("1", 24, 700.0)
        assertEquals(700.0, earlier(half, session("2", 24, 500.0, ep = 2)))
        assertEquals(0.0, earlier(half, session("3", 12, 700.0, completed = true)))
        assertEquals(0.0, earlier(session("4", 40 * 24, 700.0)))
        assertTrue(EpisodeWatchProgress(700.0).apply { play(700.0, 1300.0) }.isCompleted)
    }
}
