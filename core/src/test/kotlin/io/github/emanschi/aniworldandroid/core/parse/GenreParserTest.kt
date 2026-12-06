package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Fixture
import io.github.emanschi.aniworldandroid.core.GenreRef
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Portiert aus `GenreParserTests` (ParserTests.swift).
class GenreParserTest {
    @Test
    fun genresFromHomePage() {
        val genres = GenreParser.parseGenres(Fixture.text("home_genres.html"))
        assertTrue(genres.size > 20)
        assertTrue(GenreRef("action", "Action") in genres)
        assertTrue(GenreRef("actionkomoedie", "Actionkomödie") in genres)
        assertFalse(genres.any { it.slug in setOf("ger", "gersub", "engsub", "eng", "gerdub") })
        assertEquals(genres.size, genres.map { it.slug }.toSet().size)
    }

    @Test
    fun genreRefRejectsPaginationAndLanguages() {
        assertNull(GenreParser.genreRef("https://aniworld.to/genre/action/2", "2"))
        assertNull(GenreParser.genreRef("/genre/gersub", "GerSub"))
        assertNull(GenreParser.genreRef("/anime/stream/x", "x"))
        assertNull(GenreParser.genreRef("/genre/action?page=2", "Action"))
        assertEquals("Boys Love", GenreParser.genreRef("/genre/boys-love", " Boys Love ")?.name)
    }

    @Test
    fun genrePage() {
        val html = Fixture.text("genre_action.html")
        val items = GenreParser.parseGenrePage(html)
        assertEquals(3, items.size)
        assertEquals("compass-20-animation-project", items[0].slug)
        assertEquals("#Compass 2.0 Animation Project", items[0].title)
        assertEquals("https://aniworld.to/anime/stream/compass-20-animation-project", items[0].url)
        assertTrue(items[0].coverUrl.orEmpty().startsWith("https://aniworld.to/public/img/cover/compass-20"))
        assertEquals(37, GenreParser.lastPage(html, slug = "action"))
        assertEquals(1, GenreParser.lastPage("<html></html>", slug = "action"))
    }

    @Test
    fun seriesLists() {
        for (name in listOf("animes.html", "animes_alphabet.html")) {
            val items = GenreParser.parseSeriesList(Fixture.text(name))
            assertFalse(items.isEmpty(), name)
            assertEquals(items.size, items.map { it.slug }.toSet().size)
            assertTrue(items.all { it.url.startsWith("https://aniworld.to/anime/stream/") })
            assertTrue(items.all { it.title.isNotEmpty() })
        }
        val first = GenreParser.parseSeriesList(Fixture.text("animes.html")).first()
        assertEquals("demons-ascension", first.slug)
        assertEquals("Demon's Ascension", first.title)
    }

    @Test
    fun garbageYieldsEmpty() {
        assertEquals(emptyList<Any>(), GenreParser.parseGenres(""))
        assertEquals(emptyList<Any>(), GenreParser.parseGenrePage("<html></html>"))
        assertEquals(emptyList<Any>(), GenreParser.parseSeriesList("<html></html>"))
    }

    @Test
    fun newSiteGenrePageAndSeriesList() {
        val genreHtml = """
            <ul class="pager-list">
              <li><a class="pager-btn" href="https://aniworld.to/genre/action?page=2">2</a></li>
              <li><a class="pager-btn" href="https://aniworld.to/genre/action?page=37">37</a></li>
            </ul>
            <a href="/anime/solo-leveling" class="show-card">
              <img src="/media/images/channel/desktop/solo-leveling?format=jpg" alt="Solo Leveling">
            </a>
        """.trimIndent()
        assertEquals(37, GenreParser.lastPage(genreHtml, slug = "action"))
        val items = GenreParser.parseGenrePage(genreHtml)
        assertEquals(1, items.size)
        assertEquals("solo-leveling", items[0].slug)
        assertEquals("Solo Leveling", items[0].title)
        assertEquals("https://aniworld.to/anime/solo-leveling", items[0].url)
        assertEquals("https://aniworld.to/media/images/channel/desktop/solo-leveling?format=jpg", items[0].coverUrl)

        val listHtml = """
            <ul>
              <li class="series-item"><a href="/anime/naruto">Naruto</a></li>
              <li class="series-item"><a href="/anime/one-piece">One Piece</a></li>
            </ul>
        """.trimIndent()
        val list = GenreParser.parseSeriesList(listHtml)
        assertEquals(listOf("naruto", "one-piece"), list.map { it.slug })
        assertEquals(listOf("https://aniworld.to/anime/naruto", "https://aniworld.to/anime/one-piece"), list.map { it.url })
    }
}
