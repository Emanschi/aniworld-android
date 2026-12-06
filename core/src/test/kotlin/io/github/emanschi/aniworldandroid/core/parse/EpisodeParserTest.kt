package io.github.emanschi.aniworldandroid.core.parse

import io.github.emanschi.aniworldandroid.core.Fixture
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Portiert aus `EpisodeParserTests` (ParserTests.swift).
class EpisodeParserTest {
    private val naruto = Fixture.text("episode_naruto_s1e1.html")

    @Test
    fun languageMapCoversAllThree() {
        val map = EpisodeParser.parseLanguageMap(naruto)
        assertEquals(
            setOf(StreamLanguage.GermanDub, StreamLanguage.GermanSub, StreamLanguage.EnglishSub),
            map.values.filterNotNull().toSet(),
        )
        assertEquals(StreamLanguage.GermanDub, map[1])
        assertEquals(StreamLanguage.GermanSub, map[3])
        assertEquals(StreamLanguage.EnglishSub, map[2])
    }

    @Test
    fun classificationOrder() {
        assertEquals(StreamLanguage.GermanSub, EpisodeParser.classifyLanguage("/img/japanese-german.svg", "Deutsch"))
        assertEquals(StreamLanguage.GermanSub, EpisodeParser.classifyLanguage("", "", "mit Untertitel Deutsch"))
        assertEquals(StreamLanguage.EnglishSub, EpisodeParser.classifyLanguage("/img/japanese-english.svg"))
        assertEquals(StreamLanguage.EnglishSub, EpisodeParser.classifyLanguage("Englische Sprache"))
        assertEquals(StreamLanguage.GermanDub, EpisodeParser.classifyLanguage("/img/german.svg", "Deutsch"))
        assertNull(EpisodeParser.classifyLanguage("/img/french.svg", "Français"))
    }

    @Test
    fun hosters() {
        val hosters = EpisodeParser.parseHosters(naruto)
        assertTrue("VOE" in hosters.map { it.name }.toSet())
        for (h in hosters) {
            assertTrue(h.redirectUrl.startsWith("https://aniworld.to/redirect/"), h.redirectUrl)
            assertNotNull(h.language)
        }
        val voeDub = hosters.first { it.name == "VOE" && it.language == StreamLanguage.GermanDub }
        assertEquals(1, voeDub.languageKey)
    }

    @Test
    fun unknownLanguageKeyYieldsNullLanguage() {
        val html = """
            <div class="changeLanguageBox"><img src="/german.svg" data-lang-key="1" alt="Deutsch"></div>
            <ul><li data-lang-key="9" data-link-target="/redirect/5"><h4>VOE</h4></li></ul>
        """.trimIndent()
        val hosters = EpisodeParser.parseHosters(html)
        assertEquals(1, hosters.size)
        assertNull(hosters[0].language)
        assertEquals(9, hosters[0].languageKey)
    }

    @Test
    fun newSiteEpisodeHostersAndLanguages() {
        val html = """
            <div id="episode-links" class="host-bar">
              <div class="hb-langs">
                <button class="hb-lang" data-track-key="de" title="Synchronisation Deutsch">Audio Deutsch</button>
                <button class="hb-lang" data-track-key="ja+de" title="Audio Japanisch · Untertitel Deutsch">Untertitel Deutsch</button>
                <button class="hb-lang" data-track-key="ja+en" title="Audio Japanisch · Untertitel Englisch">Untertitel Englisch</button>
              </div>
              <ul>
                <li class="hb-host-li"><button class="hb-host-item" data-play-url="/r?t=abc" data-provider-name="VOE" data-language-label="Deutsch · Synchron" data-track-key="de" data-language-id="1">VOE</button></li>
                <li class="hb-host-li"><button class="hb-host-item" data-play-url="/r?t=def" data-provider-name="Vidmoly" data-language-label="Deutsch · Untertitel" data-track-key="ja+de" data-language-id="3">Vidmoly</button></li>
                <li class="hb-host-li"><button class="hb-host-item" data-play-url="/r?t=ghi" data-provider-name="VOE" data-language-label="Englisch · Untertitel" data-track-key="ja+en" data-language-id="2">VOE</button></li>
              </ul>
            </div>
        """.trimIndent()
        val hosters = EpisodeParser.parseHosters(html)
        assertEquals(3, hosters.size)
        assertEquals("VOE", hosters[0].name)
        assertEquals(StreamLanguage.GermanDub, hosters[0].language)
        assertEquals(1, hosters[0].languageKey)
        assertEquals("https://aniworld.to/r?t=abc", hosters[0].redirectUrl)
        assertEquals("Vidmoly", hosters[1].name)
        assertEquals(StreamLanguage.GermanSub, hosters[1].language)
        assertEquals(StreamLanguage.EnglishSub, hosters[2].language)
        assertEquals(StreamLanguage.GermanSub, EpisodeParser.classifyLanguage("Deutsch · Untertitel"))
        assertEquals(
            mapOf(1 to StreamLanguage.GermanDub, 3 to StreamLanguage.GermanSub, 2 to StreamLanguage.EnglishSub),
            EpisodeParser.parseLanguageMap(html),
        )
    }
}
