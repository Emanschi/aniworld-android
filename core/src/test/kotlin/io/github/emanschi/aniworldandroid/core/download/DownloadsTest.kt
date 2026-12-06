package io.github.emanschi.aniworldandroid.core.download

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class DownloadsTest {
    private val a = SeriesSummary("a", "Serie A", "https://aniworld.to/anime/stream/a")
    private val b = SeriesSummary("b", "Serie B", "https://aniworld.to/anime/stream/b")
    private fun ep(s: SeriesSummary, season: Int, n: Int, upcoming: Boolean = false) =
        EpisodeRef(s.slug, season, n, "Folge $n", "${s.url}/staffel-$season/episode-$n", isUpcoming = upcoming)

    @Test
    fun addingSkipsKnownAndUpcoming() {
        val now = Instant.ofEpochSecond(1_000)
        val first = Downloads.adding(emptyList(), a, listOf(ep(a, 1, 1), ep(a, 1, 2)), StreamLanguage.GermanDub, now)
        val more = Downloads.adding(first, a, listOf(ep(a, 1, 2), ep(a, 1, 3), ep(a, 1, 4, upcoming = true)), null, now)
        assertEquals(listOf("a-s1e1", "a-s1e2"), first.map { it.id })
        assertEquals(listOf("a-s1e3"), more.map { it.id })
    }

    @Test
    fun groupsBySeriesAndSortsEpisodes() {
        val t = Instant.ofEpochSecond(1_000)
        val records = listOf(
            DownloadRecord(a, ep(a, 0, 1), null, t),
            DownloadRecord(a, ep(a, 2, 1), null, t),
            DownloadRecord(a, ep(a, 1, 5), null, t),
            DownloadRecord(b, ep(b, 1, 1), null, t.plusSeconds(10)),
        )
        val groups = Downloads.grouped(records)
        assertEquals(listOf("b", "a"), groups.map { it.series.slug })
        assertEquals(listOf("a-s1e5", "a-s2e1", "a-s0e1"), groups[1].records.map { it.id })
    }

    @Test
    fun jsonRoundTrip() {
        val records = listOf(DownloadRecord(a, ep(a, 1, 2), StreamLanguage.GermanSub, Instant.ofEpochSecond(1_700_000_000)))
        assertEquals(records, DownloadsJson.decode(DownloadsJson.encode(records)))
        assertTrue(DownloadsJson.decode("kaputt").isEmpty())
        val headers = mapOf("Referer" to "https://example.org/", "User-Agent" to "UA")
        assertEquals(headers, DownloadsJson.decodeHeaders(DownloadsJson.encodeHeaders(headers)))
    }
}
