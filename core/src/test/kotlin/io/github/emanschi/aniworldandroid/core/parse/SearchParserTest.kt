package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Fixture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Portiert aus `SearchParserTests` (ParserTests.swift).
class SearchParserTest {
    private val naruto = Fixture.text("search_naruto.json")

    @Test
    fun keepsOnlySeriesRoots() {
        val series = SearchParser.parse(naruto)
        assertFalse(series.isEmpty())
        for (s in series) {
            assertTrue(s.url.startsWith("https://aniworld.to/anime/"), s.url)
            assertFalse("/staffel-" in s.url)
            assertFalse("/episode-" in s.url)
        }
    }

    @Test
    fun parsesNewSuggestApiFormat() {
        val json = """
            {
              "counts": {"shows": "2", "episodes": "1"},
              "shows": [
                {"name": "Naruto", "url": "/anime/naruto", "poster": "naruto-dlge0igr", "year": 2002},
                {"name": "Naruto Shippuden", "url": "/anime/naruto-shippuden", "poster": "", "year": 2007}
              ],
              "episodes": [
                {"name": "Ep 1", "url": "/anime/naruto/staffel-1/episode-1"}
              ]
            }
        """.trimIndent()
        val series = SearchParser.parse(json, query = "naruto")
        assertEquals(listOf("naruto", "naruto-shippuden"), series.map { it.slug })
        assertEquals("https://aniworld.to/anime/naruto", series[0].url)
        assertEquals("2002", series[0].description)
        assertEquals("https://aniworld.to/media/images/channel/desktop/naruto-dlge0igr?format=jpg", series[0].coverUrl)
        assertNull(series[1].coverUrl)
    }

    @Test
    fun stripsMarkupAndDedupes() {
        val series = SearchParser.parse(naruto)
        assertEquals(series.size, series.map { it.slug }.toSet().size)
        val first = series("naruto")
        assertEquals("Naruto", first.title)
        assertFalse("<em>" in first.description)
        assertFalse("&#" in first.description)
    }

    @Test
    fun decodesEntitiesInTitle() {
        val spinoff = series("naruto-spin-off-rock-lee-his-ninja-pals")
        assertEquals("Naruto Spin-Off: Rock Lee & His Ninja Pals", spinoff.title)
    }

    @Test
    fun handlesGarbage() {
        assertEquals(emptyList<Any>(), SearchParser.parse("[]"))
        assertEquals(emptyList<Any>(), SearchParser.parse("not json"))
        assertEquals(emptyList<Any>(), SearchParser.parse("""[{"link": "/support/frage/x", "title": "x"}]"""))
        assertEquals(emptyList<Any>(), SearchParser.parse("""[{"foo": "bar"}]"""))
        assertEquals(emptyList<Any>(), SearchParser.parse("""{"shows": "kaputt"}"""))
    }

    @Test
    fun titleMatchesFirstKeepingSiteOrder() {
        val payload = """
            [
              {"link": "/anime/stream/toradora", "title": "Toradora!"},
              {"link": "/anime/stream/frieren", "title": "<em>Frieren</em>: Beyond"},
              {"link": "/anime/stream/berghof", "title": "Die Kinder vom Berghof"},
              {"link": "/anime/stream/frieren-2", "title": "Frieren 2"}
            ]
        """.trimIndent()
        assertEquals(
            listOf("frieren", "frieren-2", "toradora", "berghof"),
            SearchParser.parse(payload, query = "frieren").map { it.slug },
        )
        assertEquals("toradora", SearchParser.parse(payload).first().slug)
    }

    @Test
    fun supportHelpers() {
        assertEquals("naruto", Support.seriesSlug("/anime/naruto"))
        assertEquals("naruto", Support.seriesSlug("https://aniworld.to/anime/stream/naruto?x=1"))
        assertNull(Support.seriesSlug("/anime/stream"))
        assertNull(Support.seriesSlug("/anime/naruto/staffel-1"))
        assertEquals(
            "https://aniworld.to/media/images/channel/a.webp?w=2&format=jpg",
            Support.jpgMediaUrl("/media/images/channel/a.webp?w=2", "https://aniworld.to"),
        )
        assertEquals(
            "https://aniworld.to/media/images/a?format=png",
            Support.jpgMediaUrl("/media/images/a?format=png", "https://aniworld.to"),
        )
        assertEquals("https://aniworld.to/public/a.jpg", Support.jpgMediaUrl("/public/a.jpg", "https://aniworld.to"))
    }

    private fun series(slug: String) = SearchParser.parse(naruto).first { it.slug == slug }
}
