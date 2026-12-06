package io.github.emanschi.aniworldandroid.core.widget

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.library.WatchEntry
import io.github.emanschi.aniworldandroid.core.stats.WatchStats
import io.github.emanschi.aniworldandroid.core.stats.WatchStreak
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class WidgetDataTest {
    private fun entry(slug: String, season: Int, number: Int, pos: Double, dur: Double, at: String, finished: Boolean = false) = WatchEntry(
        series = SeriesSummary(slug, slug.uppercase(), "u/$slug"),
        episode = EpisodeRef(slug, season, number, url = "e"),
        language = null, position = pos, duration = dur, updatedAt = Instant.parse(at), isFinished = finished,
    )

    @Test
    fun buildsContinueItemsNewestFirst() {
        val history = listOf(
            entry("a", 1, 5, 600.0, 1440.0, "2026-12-01T10:00:00Z"),
            entry("b", 0, 2, 0.0, 0.0, "2026-12-03T10:00:00Z", finished = true),
            entry("c", 2, 1, 10.0, 100.0, "2026-11-01T10:00:00Z"),
            entry("d", 2, 1, 10.0, 100.0, "2026-11-02T10:00:00Z"),
            entry("e", 2, 1, 10.0, 100.0, "2026-11-03T10:00:00Z"),
        )
        val data = WidgetData.build(history, WatchStreak(), WatchStats(), WatchStats())
        assertEquals(listOf("b", "a", "e", "d"), data.continueWatching.map { it.entry.series.slug })
        val b = data.continueWatching[0]
        assertEquals("nach Film 2", b.episodeText)
        val a = data.continueWatching[1]
        assertEquals("S1 · F5", a.episodeText)
        assertEquals(0.42, a.progress)
        assertEquals(840.0, a.remainingSeconds)
    }

    @Test
    fun formatsTexts() {
        assertEquals("3 Std. 20 Min.", WidgetFormat.duration(12_000.0))
        assertEquals("0 Min.", WidgetFormat.duration(-5.0))
        assertEquals("noch 1 Min.", WidgetFormat.remaining(10.0))
        assertEquals("noch 1 Std. 5 Min.", WidgetFormat.remaining(3_900.0))
        assertEquals("", WidgetFormat.remaining(0.0))
        assertEquals("JK", WidgetFormat.initials("Jujutsu Kaisen 2"))
    }

    @Test
    fun weekStartsOnMonday() {
        val zone = ZoneId.of("Europe/Berlin")
        val sunday = LocalDateTime.parse("2026-12-06T23:30").atZone(zone).toInstant()
        val week = WidgetData.weekInterval(sunday, zone)
        assertEquals(LocalDateTime.parse("2026-11-30T00:00").atZone(zone).toInstant(), week.start)
        assertEquals(LocalDateTime.parse("2026-12-07T00:00").atZone(zone).toInstant(), week.end)
    }
}
