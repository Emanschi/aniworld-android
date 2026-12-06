package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.Fixture
import io.github.emanschi.aniworldandroid.core.GenreRef
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.URI

// Portiert aus `SeriesParserTests` (ParserTests.swift). Die JSON-Tests für alte gespeicherte Daten
// kommen mit dem Speichern der Modelle (TODO 2.2).
class SeriesParserTest {
    private val series = Fixture.text("series_naruto.html")

    @Test
    fun seasonsIncludeFilmsLast() {
        val seasons = SeriesParser.parseSeasons(series, slug = "naruto")
        assertEquals(listOf(1, 2, 3, 4, 0), seasons.map { it.number })
        assertTrue(seasons.last().isFilms)
    }

    @Test
    fun episodesSeasonOne() {
        val eps = SeriesParser.parseEpisodes(series, slug = "naruto", season = 1)
        val first = eps.first()
        assertEquals(1, first.number)
        assertEquals(1, first.season)
        assertEquals("https://aniworld.to/anime/stream/naruto/staffel-1/episode-1", first.url)
        assertEquals("S01E01", first.code)
        assertEquals("Wer ist Naruto?", first.title)
        val nums = eps.map { it.number }
        assertEquals(nums.toSet().sorted(), nums)
    }

    @Test
    fun episodesUpcomingAreMarked() {
        // Markup der neuen Seite für angekündigte, noch nicht erschienene Folgen (/anime/demons-crest).
        val html = """
            <nav id="episode-nav">
              <a href="/anime/demons-crest/staffel-1/episode-6" class=" alphabet-link nav-link   ">6</a>
              <a href="/anime/demons-crest/staffel-1/episode-7" class=" alphabet-link nav-link   upcoming">7</a>
            </nav>
            <table><tbody>
              <tr class="episode-row  " onclick="window.location='/anime/demons-crest/staffel-1/episode-6'">
                <td class="episode-title-cell"><strong class="episode-title-ger">Sechs</strong></td>
              </tr>
              <tr class="episode-row upcoming " onclick="window.location='/anime/demons-crest/staffel-1/episode-7'">
                <td class="episode-title-cell">
                  <strong class="d-block episode-title-ger" title=""></strong>
                  <span class="text-white-50 episode-title-eng" title="Episode 7"> Episode 7 </span>
                  <span class="badge badge-upcoming mt-1"> DEMNÄCHST </span>
                  <span class="badge badge-release mt-1"> Freitag, 11.12.2026 ~13:10&nbsp;Uhr </span>
                </td>
                <td class="episode-watch-cell"><span>— TBA —</span></td>
              </tr>
            </tbody></table>
        """.trimIndent()
        val eps = SeriesParser.parseEpisodes(html, slug = "demons-crest", season = 1)
        assertEquals(listOf(6, 7), eps.map { it.number })
        assertFalse(eps[0].isUpcoming)
        assertNull(eps[0].releaseNote)
        assertEquals("Sechs", eps[0].title)
        assertTrue(eps[1].isUpcoming)
        assertEquals("Episode 7", eps[1].title)
        assertEquals("Freitag, 11.12.2026 ~13:10 Uhr", eps[1].releaseNote)
    }

    @Test
    fun episodesFilms() {
        val eps = SeriesParser.parseEpisodes(Fixture.text("films_naruto.html"), slug = "naruto", season = 0)
        assertFalse(eps.isEmpty())
        assertTrue(eps.all { it.season == 0 })
        assertEquals("https://aniworld.to/anime/stream/naruto/filme/film-1", eps.first().url)
        assertEquals("Film 1", eps.first().code)
        assertEquals("Hidden Leaf Village Grand Sports Festival! [OVA]", eps.first().title)
    }

    @Test
    fun detail() {
        val d = SeriesParser.parseDetail(series, slug = "naruto")
        assertEquals("Naruto", d.summary.title)
        assertEquals(2002, d.startYear)
        assertEquals(2007, d.endYear)
        assertTrue(d.description.startsWith("Ein riesiges neunschwänziges Fuchsmonster"))
        assertTrue(d.description.length > 300)
        assertTrue(d.coverUrl.orEmpty().startsWith("https://aniworld.to/public/img/cover/naruto-stream-cover"), d.coverUrl)
        assertEquals("aniworld.to", URI(d.backdropUrl).host)
        assertTrue("Action" in d.genres)
        assertFalse("GerSub" in d.genres)
        assertEquals(listOf(1, 2, 3, 4, 0), d.seasons.map { it.number })
        assertEquals(12, d.ageRating)
        assertTrue(GenreRef("action", "Action") in d.genreRefs)
        assertEquals(d.genres, d.genreRefs.map { it.name })
    }

    @Test
    fun ageRatingFallback() {
        val html = """<div class="series-title"><h1><span>X</span></h1></div><div class="fsk fsk16">Ab: <span>16</span></div>"""
        assertEquals(16, SeriesParser.parseDetail(html, slug = "x").ageRating)
        assertNull(SeriesParser.parseDetail("""<div class="series-title"><h1><span>X</span></h1></div>""", slug = "x").ageRating)
    }

    @Test
    fun detailWithoutTitleThrows() {
        assertThrows<AniworldException.Parsing> { SeriesParser.parseDetail("<html></html>", slug = "x") }
    }

    @Test
    fun newSiteSeriesAndFilmsAndLegacyUrlNormalization() {
        val html = """
            <div class="backdrop-picture"><picture><img data-src="/media/images/backdrop/desktop/test-bd" src="data:image/gif;base64,R0lGOD"></picture></div>
            <div class="series-hero">
              <div class="series-hero__poster"><picture><img data-src="/media/images/channel/desktop/test-p?format=jpg" src="data:image/gif;base64,R0lGOD"></picture></div>
              <h1 class="series-hero__title">Test Anime</h1>
              <p class="series-hero__meta">
                <a href="/jahr/2020">2020</a> – <a href="/jahr/2024">2024</a> · FSK 16
              </p>
              <div class="series-hero__genres">
                <a href="/genre/action">Action</a>
                <a href="/genre/fantasy" hidden>Fantasy</a>
              </div>
            </div>
            <div class="series-details"><p class="series-desc"><span data-desc-body>Eine Beschreibung.</span></p></div>
            <nav id="season-nav">
              <a href="/anime/test-anime/staffel-0" data-season-pill="0">Filme</a>
              <a href="/anime/test-anime/staffel-1" data-season-pill="1">1</a>
            </nav>
            <table><tbody>
              <tr class="episode-row" onclick="window.location='/anime/test-anime/staffel-0/episode-1'">
                <td><strong class="episode-title-ger"></strong><span class="episode-title-eng">Film Eins</span></td>
              </tr>
            </tbody></table>
        """.trimIndent()
        val detail = SeriesParser.parseDetail(html, slug = "test-anime")
        assertEquals("Test Anime", detail.summary.title)
        assertEquals("https://aniworld.to/anime/test-anime", detail.summary.url)
        assertEquals("Eine Beschreibung.", detail.description)
        assertEquals("https://aniworld.to/media/images/channel/desktop/test-p?format=jpg", detail.coverUrl)
        assertEquals("https://aniworld.to/media/images/backdrop/desktop/test-bd?format=jpg", detail.backdropUrl)
        assertEquals(2020, detail.startYear)
        assertEquals(2024, detail.endYear)
        assertEquals(16, detail.ageRating)
        assertEquals(listOf("Action", "Fantasy"), detail.genres)
        assertEquals(listOf(1, 0), detail.seasons.map { it.number })

        val films = SeriesParser.parseEpisodes(html, slug = "test-anime", season = 0)
        assertEquals(1, films.size)
        assertEquals("https://aniworld.to/anime/test-anime/staffel-0/episode-1", films[0].url)
        assertEquals("Film Eins", films[0].title)

        val base = "https://aniworld.to"
        assertEquals(
            "https://aniworld.to/anime/naruto/staffel-0/episode-2",
            Support.normalizeLegacyUrl("https://aniworld.to/anime/stream/naruto/filme/film-2", base),
        )
        assertEquals(
            "https://aniworld.to/anime/naruto/staffel-1/episode-3",
            Support.normalizeLegacyUrl("https://aniworld.to/anime/stream/naruto/staffel-1/episode-3", base),
        )
        assertEquals("https://voe.sx/e/abc", Support.normalizeLegacyUrl("https://voe.sx/e/abc", base))
    }

    @Test
    fun genreRefRejectsPaginationAndLanguages() {
        // Aus `GenreParserTests`; die übrigen Genre-Tests kommen mit TODO 1.7.
        assertNull(GenreParser.genreRef("https://aniworld.to/genre/action/2", "2"))
        assertNull(GenreParser.genreRef("/genre/gersub", "GerSub"))
        assertNull(GenreParser.genreRef("/anime/stream/x", "x"))
        assertNull(GenreParser.genreRef("/genre/action?page=2", "Action"))
        assertEquals("Boys Love", GenreParser.genreRef("/genre/boys-love", " Boys Love ")?.name)
    }
}
