package io.github.emanschi.aniworldandroid.core.library

import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.SeriesDetail
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.json.ModelJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class LibraryTest {
    private var now = Instant.parse("2026-11-01T12:00:00Z")
    private fun lib() = Library { now }

    private val naruto = SeriesSummary("naruto", "Naruto", "https://aniworld.to/anime/naruto")
    private fun ep(season: Int, number: Int, slug: String = "naruto") =
        EpisodeRef(slug, season, number, "Folge $number", "https://aniworld.to/anime/$slug/staffel-$season/episode-$number")

    private fun obj(json: String) = Json.parseToJsonElement(json) as JsonObject

    // Alte gespeicherte Daten (iOS-Tests)

    @Test
    fun episodeRefDecodesOldDataAsReleased() {
        val e = ModelJson.decodeEpisode(obj("""{"seriesSlug":"x","season":1,"number":2,"title":"T","url":"https://aniworld.to/anime/x/staffel-1/episode-2"}"""))!!
        assertFalse(e.isUpcoming)
        assertNull(e.releaseNote)
        assertEquals(e, e.copy(isUpcoming = true))
    }

    @Test
    fun seriesDetailDecodesOldDataWithoutAgeRating() {
        val old = """{"summary":{"slug":"x","title":"X","url":"https://aniworld.to/anime/stream/x","description":""},
            "description":"d","genres":["Action"],"seasons":[{"number":1}]}"""
        val d = ModelJson.decodeDetail(obj(old))!!
        assertNull(d.ageRating)
        assertEquals(emptyList<Any>(), d.genreRefs)
        assertEquals(listOf("Action"), d.genres)
        assertEquals(1, d.seasons.single().number)
    }

    @Test
    fun modelRoundTripAndLegacyCover() {
        val d = SeriesDetail(naruto.copy(coverUrl = "https://aniworld.to/media/x.jpg"), "Text", "https://aniworld.to/media/x.jpg", seasons = emptyList(), ageRating = 12)
        assertEquals(d, ModelJson.decodeDetail(ModelJson.encode(d)))
        val upcoming = ep(1, 3).copy(isUpcoming = true, releaseNote = "Freitag")
        val back = ModelJson.decodeEpisode(ModelJson.encode(upcoming))!!
        assertTrue(back.isUpcoming)
        assertEquals("Freitag", back.releaseNote)
        val legacy = ModelJson.decodeSummary(obj("""{"slug":"a","title":"A","url":"u","coverURL":"https://aniworld.to/public/img/cover/a.jpg"}"""))!!
        assertNull(legacy.coverUrl)
    }

    // Logik

    @Test
    fun progressFinishesAtNinetyPercentOrLastMinute() {
        val l = lib()
        l.updateProgress(naruto, ep(1, 1), StreamLanguage.GermanDub, 100.0, 1400.0)
        assertFalse(l.progress(ep(1, 1))!!.watched)
        assertFalse(l.history.single().isFinished)
        assertEquals(StreamLanguage.GermanDub, l.preferredLanguage("naruto"))
        l.updateProgress(naruto, ep(1, 1), null, 1345.0, 1400.0)
        assertTrue(l.progress(ep(1, 1))!!.watched)
        assertTrue(l.history.single().isFinished)
        // Einmal gesehen bleibt gesehen, auch beim Zurückspulen.
        l.updateProgress(naruto, ep(1, 1), null, 10.0, 0.0)
        assertTrue(l.progress(ep(1, 1))!!.watched)
        assertEquals(1400.0, l.progress(ep(1, 1))!!.duration)
        l.updateProgress(naruto, ep(1, 1), null, Double.NaN, 1400.0)
        assertEquals(10.0, l.progress(ep(1, 1))!!.position)
    }

    @Test
    fun historyKeepsOneEntryPerSeriesNewestFirstAndLimit() {
        val l = lib()
        repeat(55) { i ->
            val s = SeriesSummary("s$i", "S$i", "u$i")
            l.updateProgress(s, ep(1, 1, "s$i"), null, 10.0, 100.0)
        }
        assertEquals(Library.HISTORY_LIMIT, l.history.size)
        assertEquals("s54", l.history.first().series.slug)
        l.updateProgress(SeriesSummary("s54", "S54", "u"), ep(1, 2, "s54"), null, 10.0, 100.0)
        assertEquals(Library.HISTORY_LIMIT, l.history.size)
        assertEquals(2, l.history.first().episode.number)
    }

    @Test
    fun watchedMarkingAndHistory() {
        val l = lib()
        val eps = (1..5).map { ep(1, it) }
        l.markWatchedUpTo(eps[2], eps, naruto)
        assertTrue(l.allWatched(eps.take(3)))
        assertFalse(l.allWatched(eps))
        assertEquals(3, l.lastWatched("naruto")!!.episode.number)
        // Eine frühere Folge als gesehen markieren verschiebt den Verlauf nicht zurück.
        l.setWatched(true, eps[0], naruto)
        assertEquals(3, l.lastWatched("naruto")!!.episode.number)
        // Die Folge des Verlaufs auf ungesehen: Eintrag verschwindet.
        l.setWatched(false, eps[2], naruto)
        assertNull(l.lastWatched("naruto"))
        assertFalse(l.progress(eps[2])!!.watched)
        l.markWatched(listOf(eps[3], eps[4]), naruto)
        assertEquals(5, l.lastWatched("naruto")!!.episode.number)
    }

    @Test
    fun resetProgressMatchesSlugExactly() {
        val l = lib()
        val shippuden = SeriesSummary("naruto-shippuden", "Shippuden", "u")
        l.updateProgress(naruto, ep(1, 1), null, 50.0, 100.0)
        l.updateProgress(naruto, ep(2, 1), null, 50.0, 100.0)
        l.updateProgress(shippuden, ep(1, 1, "naruto-shippuden"), null, 50.0, 100.0)
        assertTrue(l.hasProgress("naruto", 1))
        assertTrue(l.resetProgress("naruto", season = 1))
        assertFalse(l.hasProgress("naruto", 1))
        assertTrue(l.hasProgress("naruto", 2))
        assertTrue(l.hasProgress("naruto-shippuden"))
        // Der Verlauf zeigt auf Staffel 2 und bleibt.
        assertNotNull(l.lastWatched("naruto"))
        assertTrue(l.resetProgress("naruto"))
        assertNull(l.lastWatched("naruto"))
        assertFalse(Library.matches("naruto-s1e2x", "naruto", null))
    }

    @Test
    fun favoritesAndCoverRefresh() {
        val l = lib()
        l.toggleFavorite(naruto)
        assertTrue(l.isFavorite("naruto"))
        l.updateProgress(naruto, ep(1, 1), null, 1.0, 100.0)
        assertTrue(l.refreshCover(naruto.copy(coverUrl = "https://aniworld.to/media/n.jpg")))
        assertEquals("https://aniworld.to/media/n.jpg", l.favorites.single().series.coverUrl)
        assertEquals("https://aniworld.to/media/n.jpg", l.history.single().series.coverUrl)
        assertFalse(l.refreshCover(naruto.copy(coverUrl = "https://aniworld.to/media/n.jpg")))
        l.toggleFavorite(naruto)
        assertFalse(l.isFavorite("naruto"))
        assertEquals("Naruto", l.knownTitle("naruto"))
    }

    @Test
    fun customSkipsFallBackToSeason() {
        val l = lib()
        l.setCustomSkip(CustomSkip("naruto", 1, null, introStart = 0.0, introEnd = 90.0, updatedAt = Instant.EPOCH))
        assertEquals(90.0, l.customSkip("naruto", 1, 7)!!.introEnd)
        assertEquals(now, l.customSkip("naruto", 1, 7)!!.updatedAt)
        l.setCustomSkip(CustomSkip("naruto", 1, 7, outroStart = 1300.0, outroEnd = 1390.0, updatedAt = now))
        // Ein alter Eintrag nur mit Outro verdeckt das Intro der Staffel nicht.
        assertEquals(90.0, l.customSkip("naruto", 1, 7)!!.introEnd)
        l.removeCustomSkip("naruto|s1|e7")
        assertTrue(l.customSkip("naruto", 1, 7)!!.hasIntro)
    }

    @Test
    fun libraryJsonRoundTrip() {
        val l = lib()
        l.toggleFavorite(naruto)
        l.updateProgress(naruto, ep(1, 2), StreamLanguage.GermanSub, 300.0, 1400.0)
        l.setCustomSkip(CustomSkip("naruto", 1, 2, 10.0, 100.0, updatedAt = now))
        l.muteSkipPrompt("bleach")
        l.removeFromHistory("other")
        val back = LibraryJson.decode(LibraryJson.encode(l))!!
        assertEquals(l.favorites, back.favorites)
        assertEquals(l.history, back.history)
        assertEquals(l.progressByEpisode, back.progressByEpisode)
        assertEquals(l.languageBySlug, back.languageBySlug)
        assertEquals(l.customSkips, back.customSkips)
        assertEquals(setOf("bleach"), back.mutedSkipPromptSlugs)
        assertEquals(l.historyTombstones, back.historyTombstones)
        assertNull(LibraryJson.decode("[]"))
        assertTrue(LibraryJson.decode("{}")!!.favorites.isEmpty())
    }
}
