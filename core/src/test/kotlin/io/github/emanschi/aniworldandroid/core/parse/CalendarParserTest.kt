package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.CalendarDay
import io.github.emanschi.aniworldandroid.core.CalendarRelease
import io.github.emanschi.aniworldandroid.core.Fixture
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.StreamLanguage.EnglishSub
import io.github.emanschi.aniworldandroid.core.StreamLanguage.GermanDub
import io.github.emanschi.aniworldandroid.core.StreamLanguage.GermanSub
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate

// Portiert aus `CalendarParserTests` (ParserTests.swift).
class CalendarParserTest {
    private fun rel(code: String, language: StreamLanguage?, time: String) = CalendarRelease(code, language, time)

    private fun item(slug: String, code: String, flag: String, time: String) = """
        <div class="col-md-15"><a href="/anime/stream/$slug" target="_blank">
        <img src="data:image/png;base64,AAAA" data-src="/public/img/cover/$slug.png" alt="$slug Cover">
        <h3 class="seriesTitle">Firefly Wedding</h3>
        <small>$code <img src="data:image/png;base64,AAAA" class="flag" data-src="/public/img/$flag.svg" alt="" title=""></small>
        <small>~ $time Uhr</small></a></div>
    """.trimIndent()

    @Test
    fun parsesDays() {
        val days = CalendarParser.parse(Fixture.text("animekalender.html"))
        assertEquals(2, days.size)
        assertEquals("Donnerstag, 05.11.2026 (heute)", days[0].title)
        val first = days[0].entries.first()
        assertEquals("fx-fighter-kurumichan", first.series.slug)
        assertEquals("FX Fighter KURUMICHAN", first.series.title)
        assertEquals("https://aniworld.to/anime/stream/fx-fighter-kurumichan", first.series.url)
        // Die Fixture führt die Serie zweimal (GerSub und EngSub); beide landen in einem Eintrag.
        assertEquals("S01E06 GerSub/EngSub · 13:40", first.info)
        assertEquals(listOf(rel("S01E06", GermanSub, "13:40"), rel("S01E06", EnglishSub, "13:40")), first.releases)
        assertNotNull(first.series.coverUrl)
        val all = days.flatMap { it.entries }
        assertEquals(all.size, all.map { it.id }.toSet().size)
    }

    @Test
    fun dayTitles() {
        val date = CalendarParser.date("Donnerstag, 05.11.2026 (heute)")
        assertEquals(LocalDate.of(2026, 11, 5), date)
        val day = CalendarDay("x", emptyList(), date)
        assertEquals("Heute", day.displayTitle(LocalDate.of(2026, 11, 5)))
        assertEquals("Morgen", day.displayTitle(LocalDate.of(2026, 11, 4)))
        assertEquals("Gestern", day.displayTitle(LocalDate.of(2026, 11, 6)))
        assertEquals("Donnerstag, 05.11.", day.displayTitle(LocalDate.of(2026, 11, 1)))
        assertEquals("roh", CalendarDay("roh", emptyList()).displayTitle())
        assertNull(CalendarParser.date("ohne Datum"))
        assertNull(CalendarParser.date("Montag, 31.02.2026"))
    }

    @Test
    fun groupsLanguagesPerSeriesAndDay() {
        val f = "firefly-wedding"
        val day1 = listOf(
            item(f, "S01E05", "japanese-english", "17:10"),
            item("other", "S02E01", "japanese-german", "10:00"),
            item(f, "S01E05", "japanese-german", "17:10"),
            item(f, "S01E05", "japanese-german", "17:10"), // exaktes Duplikat
            item(f, "S01E02", "german", "18:30"),
        ).joinToString("")
        val day2 = item(f, "S01E06", "japanese-german", "17:10")
        val html = """
            <section class="calendarList"><h3>Donnerstag, 05.11.2026 (heute)</h3><div class="seriesListContainer">$day1</div></section>
            <section class="calendarList"><h3>Freitag, 06.11.2026</h3><div class="seriesListContainer">$day2</div></section>
        """.trimIndent()
        val days = CalendarParser.parse(html)
        assertEquals(2, days.size)
        assertEquals(listOf(f, "other"), days[0].entries.map { it.series.slug })
        val entry = days[0].entries[0]
        assertEquals("Donnerstag, 05.11.2026 (heute)|/anime/stream/firefly-wedding", entry.id)
        assertEquals(listOf(GermanDub, GermanSub, EnglishSub), entry.releases.map { it.language })
        assertEquals(listOf("S01E02", "S01E05", "S01E05"), entry.releases.map { it.code })
        assertEquals(listOf("18:30", "17:10", "17:10"), entry.releases.map { it.time })
        assertEquals("S01E02 GerDub 18:30 · S01E05 GerSub/EngSub 17:10", entry.info)
        assertEquals("S02E01 GerSub · 10:00", days[0].entries[1].info)
        assertEquals(1, days[1].entries.size)
        assertEquals("Freitag, 06.11.2026|/anime/stream/firefly-wedding", days[1].entries[0].id)
        assertEquals(listOf("S01E06"), days[1].entries[0].releases.map { it.code })
        assertEquals(LocalDate.of(2026, 11, 6), days[1].date)
    }

    @Test
    fun infoSharedTimeAndMissingLanguage() {
        assertEquals(
            "S01E02 GerDub · S01E05 GerSub/EngSub · 17:10",
            CalendarParser.info(listOf(rel("S01E02", GermanDub, "17:10"), rel("S01E05", GermanSub, "17:10"), rel("S01E05", EnglishSub, "17:10"))),
        )
        assertEquals(
            "S03E03 GerDub 16:10 · S03E06 GerSub/EngSub 16:40",
            CalendarParser.info(listOf(rel("S03E03", GermanDub, "16:10"), rel("S03E06", GermanSub, "16:40"), rel("S03E06", EnglishSub, "16:40"))),
        )
        assertEquals("S01E06 · 13:40", CalendarParser.info(listOf(rel("S01E06", null, "13:40"))))
        assertEquals("", CalendarParser.info(listOf(rel("", null, ""))))
    }

    @Test
    fun infoNeverMergesDubWithSub() {
        assertEquals(
            "S01E01 GerDub · S01E01 GerSub/EngSub · 23:59",
            CalendarParser.info(listOf(rel("S01E01", GermanDub, "23:59"), rel("S01E01", GermanSub, "23:59"), rel("S01E01", EnglishSub, "23:59"))),
        )
    }

    @Test
    fun sortsEpisodesWithinLanguage() {
        val f = "demons-crest"
        val items = listOf(
            item(f, "S01E02", "japanese-german", "17:10"),
            item(f, "S01E01", "japanese-german", "17:10"),
            item(f, "S01E02", "german", "18:00"),
            item(f, "S01E01", "german", "18:00"),
        ).joinToString("")
        val html = """<section class="calendarList"><h3>Donnerstag, 05.11.2026 (heute)</h3><div class="seriesListContainer">$items</div></section>"""
        val entry = CalendarParser.parse(html).first().entries.first()
        assertEquals(listOf("S01E01", "S01E02", "S01E01", "S01E02"), entry.releases.map { it.code })
        assertEquals(listOf(GermanDub, GermanDub, GermanSub, GermanSub), entry.releases.map { it.language })
    }

    @Test
    fun garbageYieldsEmpty() {
        assertEquals(emptyList<Any>(), CalendarParser.parse(""))
        assertEquals(emptyList<Any>(), CalendarParser.parse("""<section class="calendarList"><h3>Montag</h3></section>"""))
        assertEquals(emptyList<Any>(), CalendarParser.parseJson("{}"))
        assertEquals(emptyList<Any>(), CalendarParser.parseJson("kein json"))
    }

    @Test
    fun parsesCalendarJson() {
        val json = """
            {
              "2026-12-02": [
                {
                  "date": "2026-12-02", "time": "17:10", "title": "Sasaki and Peeps",
                  "language": "Deutsch · Untertitel", "language_id": 3, "track": {"key": "ja+de"},
                  "season": 2, "episode": 8,
                  "url": "/anime/sasaki-and-peeps/staffel-2/episode-8",
                  "cover_url": "/media/images/channel/desktop/sasaki-and-peeps-rxtmftk5"
                },
                {
                  "date": "2026-12-02", "time": "17:10", "title": "Sasaki and Peeps",
                  "language": "Deutsch · Synchron", "language_id": 1, "track": {"key": "de"},
                  "season": 1, "episode": 4,
                  "url": "/anime/sasaki-and-peeps/staffel-1/episode-4",
                  "cover_url": "/media/images/channel/desktop/sasaki-and-peeps-rxtmftk5"
                }
              ]
            }
        """.trimIndent()
        val days = CalendarParser.parseJson(json)
        assertEquals(1, days.size)
        assertEquals("Mittwoch, 02.12.2026", days[0].title)
        assertEquals(LocalDate.of(2026, 12, 2), days[0].date)
        val entry = days[0].entries.first()
        assertEquals("sasaki-and-peeps", entry.series.slug)
        assertEquals("https://aniworld.to/anime/sasaki-and-peeps", entry.series.url)
        assertEquals("https://aniworld.to/media/images/channel/desktop/sasaki-and-peeps-rxtmftk5?format=jpg", entry.series.coverUrl)
        assertEquals(listOf(GermanDub, GermanSub), entry.releases.map { it.language })
        assertEquals("S01E04 GerDub · S02E08 GerSub · 17:10", entry.info)
    }
}
