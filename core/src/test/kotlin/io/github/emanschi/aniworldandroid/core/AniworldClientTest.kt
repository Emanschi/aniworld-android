package io.github.emanschi.aniworldandroid.core

import io.github.emanschi.aniworldandroid.core.http.HttpClient
import io.github.emanschi.aniworldandroid.core.http.RequestThrottle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.time.Duration

// Portiert aus `GenrePagingTests` (GenrePagingTests.swift), dazu Suche, Kalender und Adressen.
class AniworldClientTest {
    @TempDir
    lateinit var tmp: File

    private fun page(slugs: List<String>, last: Int): String {
        val items = slugs.joinToString("") {
            """<a href="/anime/$it" class="show-card"><img src="/media/images/channel/desktop/$it?format=jpg" alt="${it.uppercase()}"></a>"""
        }
        return """<html><body>$items<ul class="pager-list"><a class="pager-btn" href="https://aniworld.to/genre/test?page=2">2</a><a class="pager-btn" href="https://aniworld.to/genre/test?page=$last">Ende</a></ul></body></html>"""
    }

    private fun client(http: FakeHttp, cache: File? = null, clock: () -> Long = System::currentTimeMillis) =
        AniworldClient(
            http = HttpClient(http, RequestThrottle(gap = Duration.ZERO), backoffScale = 0.0),
            genreCacheDirectory = cache,
            clock = clock,
        )

    @Test
    fun pagesMergeInOrderWithProgressAndDiskCache() = runTest {
        val base = "https://aniworld.to/genre/test"
        val http = FakeHttp(
            mapOf(
                base to FakeHttp.ok(page(listOf("a", "b"), 3)),
                "$base?page=2" to FakeHttp.ok(page(listOf("c", "a"), 3)),
                "$base?page=3" to FakeHttp.ok(page(listOf("d"), 3)),
            ),
        )
        val dir = File(tmp, "genres")
        val progress = mutableListOf<Int>()
        val list = client(http, dir).seriesInGenre("Test") { progress += it.size }
        assertEquals(listOf("a", "b", "c", "d"), list.map { it.slug })
        assertEquals(2, progress.first(), "die erste Seite wird sofort gemeldet")
        assertEquals(4, progress.last())
        assertEquals(progress.sorted(), progress, "die Liste wächst nur")
        assertEquals("https://aniworld.to/media/images/channel/desktop/a?format=jpg", list.first().coverUrl)

        // Ein neuer Client (Neustart der App) liest den Zwischenspeicher, ohne das Netz zu benutzen.
        val offline = FakeHttp().apply { failAll = true }
        val cached = client(offline, dir).seriesInGenre("test")
        assertEquals(listOf("a", "b", "c", "d"), cached.map { it.slug })
        assertTrue(offline.requested.isEmpty())
        assertEquals(list, cached)
    }

    @Test
    fun memoryCacheAndExpiredDiskCache() = runTest {
        val base = "https://aniworld.to/genre/solo"
        val http = FakeHttp(mapOf(base to FakeHttp.ok(page(listOf("x"), 1))))
        var now = 1_000_000L
        val dir = File(tmp, "g2")
        val c = client(http, dir) { now }
        c.seriesInGenre("solo")
        c.seriesInGenre("solo")
        assertEquals(1, http.requested.size, "zweiter Aufruf aus dem Speicher")

        now += AniworldClient.GENRE_DISK_LIFETIME_MILLIS + 1
        val fresh = FakeHttp(mapOf(base to FakeHttp.ok(page(listOf("y"), 1))))
        assertEquals(listOf("y"), client(fresh, dir) { now }.seriesInGenre("solo").map { it.slug })
        assertEquals(listOf(base), fresh.requested, "abgelaufener Plattenspeicher wird neu geladen")
    }

    @Test
    fun invalidGenreSlugYieldsEmpty() = runTest {
        val http = FakeHttp()
        assertEquals(emptyList<SeriesSummary>(), client(http).seriesInGenre(" / "))
        assertEquals(emptyList<SeriesSummary>(), client(http).seriesInGenre("a/b"))
        assertTrue(http.requested.isEmpty())
    }

    @Test
    fun mergeDedupesAcrossPages() {
        fun s(slug: String) = SeriesSummary(slug, slug, "https://x/$slug")
        val merged = AniworldClient.merge(mapOf(2 to listOf(s("b"), s("a")), 1 to listOf(s("a")), 3 to listOf(s("c"))))
        assertEquals(listOf("a", "b", "c"), merged.map { it.slug })
    }

    @Test
    fun summariesRoundTripAndDropLegacyCovers() {
        val json = """
            [{"slug":"one-piece","title":"One Piece","url":"https://aniworld.to/anime/stream/one-piece","description":"",
              "coverURL":"https://aniworld.to/public/img/cover/one-piece-stream-cover.jpg"},
             {"slug":"naruto","title":"Naruto","url":"https://aniworld.to/anime/naruto",
              "coverURL":"https://aniworld.to/media/images/channel/desktop/naruto?format=jpg"}]
        """.trimIndent()
        val items = AniworldClient.decodeSummaries(json)
        assertNull(items[0].coverUrl)
        assertEquals("https://aniworld.to/media/images/channel/desktop/naruto?format=jpg", items[1].coverUrl)
        assertEquals("", items[1].description)
        assertEquals(items, AniworldClient.decodeSummaries(AniworldClient.encodeSummaries(items)))
    }

    @Test
    fun searchEncodesQueryAndSendsAjaxHeaders() = runTest {
        val url = "https://aniworld.to/api/search/suggest?term=K%C3%B6nig%20der%20Ninja"
        val http = FakeHttp(mapOf(url to FakeHttp.ok("""{"shows":[{"name":"Naruto","url":"/anime/naruto","poster":"","year":2002}]}""")))
        val result = client(http).search("  König der Ninja ")
        assertEquals(listOf("naruto"), result.map { it.slug })
        assertEquals(listOf(url), http.requested)
        assertEquals(emptyList<SeriesSummary>(), client(http).search("   "))
        assertEquals("a-._~%2F%3F", AniworldClient.percentEncode("a-._~/?"))
    }

    @Test
    fun searchHttpErrorThrows() = runTest {
        val e = org.junit.jupiter.api.assertThrows<AniworldException.Http> { client(FakeHttp()).search("x") }
        assertEquals(404, e.status)
    }

    @Test
    fun hostersUseCanonicalEpisodeUrl() = runTest {
        val canonical = "https://aniworld.to/anime/naruto/staffel-0/episode-2"
        val html = """<ul><li data-lang-key="1" data-link-target="/redirect/5"><h4>VOE</h4></li></ul>"""
        val http = FakeHttp(mapOf(canonical to FakeHttp.ok(html)))
        val episode = EpisodeRef("naruto", 0, 2, url = "https://aniworld.to/anime/stream/naruto/filme/film-2")
        assertEquals(canonical, AniworldClient.canonicalUrl(episode))
        val hosters = client(http).hosters(episode)
        assertEquals(listOf("VOE"), hosters.map { it.name })
        assertEquals(listOf(canonical), http.requested)
    }

    @Test
    fun calendarFromJsonApi() = runTest {
        val json = """{"2026-12-02":[{"time":"17:10","title":"X","track":{"key":"de"},"season":1,"episode":4,"url":"/anime/x/staffel-1/episode-4"}]}"""
        val http = FakeHttp(mapOf("https://aniworld.to/api/calendar" to FakeHttp.ok(json)))
        val days = client(http).releaseCalendar()
        assertEquals("S01E04 GerDub · 17:10", days.single().entries.single().info)
    }
}
