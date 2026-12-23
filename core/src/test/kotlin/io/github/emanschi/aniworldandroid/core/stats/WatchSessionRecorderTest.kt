package io.github.emanschi.aniworldandroid.core.stats

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class WatchSessionRecorderTest {
    private val series = SeriesSummary("s", "Serie", "https://aniworld.to/anime/stream/s")
    private val ep = EpisodeRef("s", 1, 1, "Eins", "u")
    private val stored = linkedMapOf<String, WatchSession>()
    private val finals = mutableListOf<WatchSession>()
    private val recorder = WatchSessionRecorder("dev", { s, final ->
        stored[s.id] = s
        if (final) finals += s
    }, { WatchStreak.compute(stored.values.toList(), t0.plusSeconds(10_000)) })
    private val t0 = Instant.parse("2026-12-06T18:00:00Z")

    private fun play(fromSecond: Long, seconds: Long, duration: Double = 1400.0, startPos: Double = 0.0) {
        for (i in 0..seconds) {
            recorder.tick(t0.plusSeconds(fromSecond + i), startPos + i, duration, isPlaying = true, rate = 1.0)
        }
    }

    @Test
    fun countsOnlyPlayingTimeAndDropsShortSessions() {
        recorder.prepare(WatchSessionRecorder.Context(series, ep, null, "VOE", false))
        play(0, 20)
        recorder.finish()
        assertTrue(finals.isEmpty())
        play(100, 120)
        recorder.finish()
        assertEquals(1, finals.size)
        assertEquals(120.0, finals[0].watchedSeconds, 0.01)
        assertFalse(finals[0].completed)
    }

    @Test
    fun longPauseSplitsSession() {
        recorder.prepare(WatchSessionRecorder.Context(series, ep, null, "VOE", false))
        play(0, 60)
        play(60 + 11 * 60, 60)
        recorder.finish()
        assertEquals(2, finals.size)
    }

    @Test
    fun completionIsStoredAndExtendsStreak() {
        var extended: Int? = null
        recorder.onStreakExtended = { extended = it }
        recorder.prepare(WatchSessionRecorder.Context(series, ep, null, "VOE", true))
        play(0, 190, duration = 200.0)
        assertTrue(finals.any { it.completed && it.wasOffline })
        assertEquals(1, extended)
    }

    @Test
    fun seekingToTheEndIsNotCompleted() {
        var extended: Int? = null
        recorder.onStreakExtended = { extended = it }
        recorder.prepare(WatchSessionRecorder.Context(series, ep, null, "VOE", false))
        play(0, 40)
        play(41, 40, startPos = 1350.0)
        recorder.markEnded()
        recorder.finish()
        assertTrue(finals.none { it.completed })
        assertEquals(null, extended)
    }

    @Test
    fun streamedBytesBelongToTheSession() {
        recorder.prepare(WatchSessionRecorder.Context(series, ep, null, "VOE", false))
        recorder.addBytes(10, cellular = true)
        play(0, 60)
        recorder.addBytes(5, cellular = true)
        recorder.addBytes(7, cellular = false)
        recorder.finish()
        assertEquals(15L, finals.single().bytesCellular)
        assertEquals(7L, finals.single().bytesWifi)
    }
}
