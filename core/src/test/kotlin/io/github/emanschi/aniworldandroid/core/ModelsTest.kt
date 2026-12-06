package io.github.emanschi.aniworldandroid.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.coroutines.startCoroutine

class ModelsTest {
    private fun episode(season: Int = 1, number: Int = 3, upcoming: Boolean = false, note: String? = null) =
        EpisodeRef(
            seriesSlug = "demons-crest",
            season = season,
            number = number,
            url = "https://aniworld.to/anime/stream/demons-crest/staffel-$season/episode-$number",
            isUpcoming = upcoming,
            releaseNote = note,
        )

    @Test
    fun episodeCode() {
        assertEquals("S01E03", episode().code)
        assertEquals("S12E105", episode(season = 12, number = 105).code)
        assertEquals("Film 2", episode(season = 0, number = 2).code)
        assertEquals("demons-crest-s1e3", episode().id)
    }

    @Test
    fun episodeEqualityIgnoresReleaseState() {
        val upcoming = episode(upcoming = true, note = "Freitag, 11.12.2026 ~13:10 Uhr")
        val released = episode()
        assertEquals(upcoming, released)
        assertEquals(upcoming.hashCode(), released.hashCode())
        assertEquals(1, setOf(upcoming, released).size)
        assertNotEquals(released, episode(number = 4))
    }

    @Test
    fun seasonTitle() {
        assertEquals("Filme", SeasonRef(0).title)
        assertTrue(SeasonRef(0).isFilms)
        assertEquals("Staffel 2", SeasonRef(2).title)
    }

    @Test
    fun legacyCover() {
        assertTrue(SeriesSummary.isLegacyCover("https://aniworld.to/public/img/cover/one-piece.jpg"))
        assertFalse(SeriesSummary.isLegacyCover("https://aniworld.to/media/images/channel/one-piece.webp"))
        assertFalse(SeriesSummary.isLegacyCover(null))
        assertFalse(SeriesSummary.isLegacyCover("kein url ::"))

        val old = SeriesSummary("one-piece", "One Piece", "https://aniworld.to/anime/stream/one-piece",
            coverUrl = "https://aniworld.to/public/img/cover/one-piece.jpg")
        assertNull(old.withoutLegacyCover().coverUrl)
        val current = old.copy(coverUrl = "https://aniworld.to/media/images/channel/one-piece.webp")
        assertEquals(current, current.withoutLegacyCover())
    }

    @Test
    fun calendarDisplayTitle() {
        // Wie im iOS-Test: der Tag ist Donnerstag, 05.11.2026.
        val day = CalendarDay("Donnerstag, 05.11.2026 (heute)", emptyList(), LocalDate.of(2026, 11, 5))
        assertEquals("Heute", day.displayTitle(LocalDate.of(2026, 11, 5)))
        assertEquals("Morgen", day.displayTitle(LocalDate.of(2026, 11, 4)))
        assertEquals("Gestern", day.displayTitle(LocalDate.of(2026, 11, 6)))
        assertEquals("Donnerstag, 05.11.", day.displayTitle(LocalDate.of(2026, 11, 1)))
        assertEquals("roh", CalendarDay("roh", emptyList()).displayTitle())
    }

    @Test
    fun languagesAndSkipTypes() {
        assertEquals(StreamLanguage.GermanSub, StreamLanguage.fromKey("ger-sub"))
        assertNull(StreamLanguage.fromKey("fr-dub"))
        assertEquals("GerDub", StreamLanguage.GermanDub.shortName)
        assertEquals(
            listOf(StreamLanguage.GermanDub, StreamLanguage.GermanSub, StreamLanguage.EnglishSub),
            StreamPreferences.Default.languagePriority,
        )

        assertEquals(SkipType.MixedOp, SkipType.fromKey("mixed-op"))
        assertTrue(SkipType.MixedOp.isOpening)
        assertTrue(SkipType.Ed.isEnding)
        assertTrue(SkipType.Recap.isRecap)
        assertEquals("Outro überspringen", SkipType.MixedEd.buttonTitle)
        assertEquals(30.0, SkipInterval(60.0, 90.0).duration)
        assertEquals(0.0, SkipInterval(90.0, 60.0).duration)
    }

    @Test
    fun serviceDefaults() {
        val series = listOf(SeriesSummary("a", "A", "https://aniworld.to/anime/stream/a"))
        val service = object : AniworldService {
            override suspend fun search(query: String) = emptyList<SeriesSummary>()
            override suspend fun seriesDetail(slug: String) = error("nicht benutzt")
            override suspend fun episodes(slug: String, season: Int) = emptyList<EpisodeRef>()
            override suspend fun hosters(episode: EpisodeRef) = emptyList<HosterLink>()
            override fun availableLanguages(hosters: List<HosterLink>, preferences: StreamPreferences) =
                emptyList<StreamLanguage>()
            override suspend fun resolveStream(
                hosters: List<HosterLink>, language: StreamLanguage?, preferences: StreamPreferences,
                verify: Boolean, excluding: Set<String>,
            ) = throw AniworldException.NoPlayableStream()
            override suspend fun homeSections() = emptyList<HomeSection>()
            override suspend fun seriesInGenre(slug: String) = series
        }

        val reported = mutableListOf<List<SeriesSummary>>()
        val result = runSuspend { service.seriesInGenre("action") { reported += it } }
        assertEquals(series, result)
        assertEquals(listOf(series), reported)
        assertEquals(emptyList<SkipTime>(), runSuspend { service.skipTimes("A", "a", 1, 1) })
        assertTrue(runCatching { runSuspend { service.resolveVerifiedRedirect("https://x", "VOE", null, true) } }
            .exceptionOrNull() is AniworldException.NoPlayableStream)
    }
}

/** Führt eine suspend-Funktion ohne Coroutine-Bibliothek aus (nur für Tests ohne echtes Warten). */
private fun <T> runSuspend(block: suspend () -> T): T {
    var outcome: Result<T>? = null
    block.startCoroutine(kotlin.coroutines.Continuation(kotlin.coroutines.EmptyCoroutineContext) { outcome = it })
    return checkNotNull(outcome) { "suspendiert unerwartet" }.getOrThrow()
}
