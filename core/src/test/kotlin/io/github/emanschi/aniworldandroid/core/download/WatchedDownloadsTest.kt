package io.github.emanschi.aniworldandroid.core.download

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/** Portiert aus `WatchedDownloadsTests` (iOS). */
class WatchedDownloadsTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private fun ep(season: Int, number: Int, upcoming: Boolean = false) = EpisodeRef("a", season, number, "", "u", upcoming)
    private fun p(offset: Long, watched: Boolean = true) = EpisodeProgress(10.0, 100.0, watched, now.plusSeconds(offset))

    @Test
    fun removesOnlyEpisodesWatchedAfterDownload() {
        val items = (1..5).map { WatchedDownloads.Item(ep(1, it).id, now) }
        val progress = mapOf(ep(1, 1).id to p(10), ep(1, 2).id to p(-10), ep(1, 3).id to p(10, false), ep(1, 4).id to p(10))
        assertEquals(listOf(ep(1, 1).id), WatchedDownloads.removable(items, progress, playing = ep(1, 4).id))
        assertEquals(listOf(1, 2, 4).map { ep(1, it).id }, WatchedDownloads.watched(items.map { it.id }, progress))
    }

    @Test
    fun refillTakesNextOpenEpisodesAcrossSeasons() {
        val list = listOf(ep(0, 1), ep(2, 1), ep(2, 2), ep(1, 1), ep(1, 2), ep(1, 3), ep(2, 3, upcoming = true))
        assertEquals(
            listOf(ep(1, 2), ep(1, 3), ep(2, 1)),
            WatchedDownloads.refillTargets(list, 1, 2, 3, emptyMap(), emptySet()),
        )
        assertEquals(
            listOf(ep(1, 3), ep(2, 2)),
            WatchedDownloads.refillTargets(list, 1, 2, 3, mapOf(ep(1, 2).id to p(0)), setOf(ep(2, 1).id)),
        )
        assertEquals("one-shot", WatchedDownloads.slugOf("one-shot-s2e13"))
        assertNull(WatchedDownloads.slugOf("x"))
    }

    @Test
    fun offlineNextNeverSkipsAGap() {
        assertEquals(2, WatchedDownloads.next(ep(1, 1), listOf(ep(1, 1), ep(1, 2)))?.number)
        assertNull(WatchedDownloads.next(ep(1, 1), listOf(ep(1, 1), ep(1, 3))))
        assertTrue(WatchedDownloads.hasGap(ep(1, 1), listOf(ep(1, 1), ep(1, 3))))
        assertFalse(WatchedDownloads.hasGap(ep(1, 1), listOf(ep(1, 1))))
        assertNull(WatchedDownloads.next(ep(1, 1), listOf(ep(1, 3), ep(2, 1))))
        assertEquals(2, WatchedDownloads.next(ep(1, 12), listOf(ep(1, 12), ep(2, 1)))?.season)
        assertNull(WatchedDownloads.next(ep(0, 1), listOf(ep(0, 1), ep(1, 1))))
    }

    @Test
    fun nextEpisodeIsOfferedInTheLastPart() {
        assertFalse(EpisodeProgress.offersNext(1290.0, 1440.0))
        assertTrue(EpisodeProgress.offersNext(1296.0, 1440.0))
        assertFalse(EpisodeProgress.offersNext(1440.0, 1440.0))
        assertFalse(EpisodeProgress.offersNext(6600.0, 7200.0))
        assertTrue(EpisodeProgress.offersNext(6900.0, 7200.0))
        assertFalse(EpisodeProgress.offersNext(0.0, 0.0))
    }
}
