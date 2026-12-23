package io.github.emanschi.aniworldandroid.core.diagnostics

import io.github.emanschi.aniworldandroid.core.AniworldException
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant

/** Portiert aus `EventLogTests` (iOS). */
class EventLogTest {
    @TempDir lateinit var dir: File

    @Test
    fun errorsNeverNameSeriesOrSearch() {
        assertEquals(
            "HTTP 404 · aniworld.to/api/search/suggest",
            EventLog.summary(AniworldException.Http(404, "https://aniworld.to/api/search/suggest?term=geheim")),
        )
        assertEquals(
            "HTTP 500 · aniworld.to/anime/stream/…/…/…",
            EventLog.summary(AniworldException.Http(500, "https://aniworld.to/anime/stream/geheim/staffel-1/episode-2")),
        )
        assertFalse(EventLog.summary(FileNotFoundException("geheim.mp4")).contains("geheim"))
    }

    @Test
    fun outsideTextIsCleaned() {
        val text = EventLog.clean("Gesperrt: 203.0.113.7 2001:db8::1 name@example.org https://x.example/a?t=1 ```\n" + "a1".repeat(20))
        for (secret in listOf("203.0", "2001", "db8", "example", "`", "\n", "a1a1")) assertFalse(secret in text, "$secret in $text")
    }

    @Test
    fun repeatsCollapseOldestGoAndCancellationIsNoError() {
        val log = EventLog(null)
        log.addError(LogStep.HomeFailed, CancellationException())
        log.addError(LogStep.HomeFailed, AniworldException.Cancelled())
        assertTrue(log.events.isEmpty())
        repeat(2) { log.add(LogStep.HomeLoaded) }
        assertEquals(listOf(2), log.events.map { it.count })
        repeat(EventLog.CAPACITY) { log.add(LogStep.DownloadStarted); log.add(LogStep.DownloadDone) }
        assertEquals(EventLog.CAPACITY, log.events.size)
    }

    @Test
    fun survivesRestartAndClear() {
        val file = File(dir, "ereignisse.json")
        val now = Instant.ofEpochSecond(1_800_000_000)
        val log = EventLog(file) { now }
        log.add(LogStep.StreamStarted, hoster = "VOE")
        log.flush()
        assertEquals(log.events, EventLog(file).events)
        log.clear()
        log.flush()
        assertTrue(EventLog(file).events.isEmpty())
    }

    @Test
    fun reportFitsIntoLinkAndKeepsNewest() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val events = (0 until 100).map {
            LoggedEvent(now.minusSeconds((100L - it) * 60), "Übertragung für Schritt $it", "HTTP 404 · aniworld.to/anime/stream/…", true)
        }
        val report = ErrorReport.create(events, listOf("App 0.2.0"), now)
        assertTrue(report.issueUrl.length <= ErrorReport.MAX_URL_LENGTH)
        assertTrue(report.text.startsWith("App 0.2.0\n"))
        assertTrue("Schritt 99 (" in report.text)
        assertFalse("Schritt 0 (" in report.text)
        assertTrue("Noch keine Ereignisse" in ErrorReport.create(emptyList(), listOf("App")).text)
        assertEquals("vor 59 s", ErrorReport.age(59))
        assertEquals("vor 1 h", ErrorReport.age(3600))
    }
}
