package io.github.emanschi.aniworldandroid.core.extract

import io.github.emanschi.aniworldandroid.core.FakeHttp
import io.github.emanschi.aniworldandroid.core.Fixture
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Portiert aus `ExtractorTests` (ResolverTests.swift), Vidmoly-Teil.
class VidmolyExtractorTest {
    @Test
    fun parseEmbed() {
        val url = checkNotNull(VidmolyExtractor.parseEmbed(Fixture.text("embed_vidmoly.html")))
        assertTrue(url.startsWith("https://"), url)
        assertTrue(".m3u8" in url, url)
        assertNull(VidmolyExtractor.parseEmbed("<html>nothing</html>"))
    }

    @Test
    fun extractSetsRefererWithSlash() = runTest {
        val http = FakeHttp(
            mapOf(
                "https://aniworld.to/redirect/2" to
                    FakeHttp.Canned(200, Fixture.text("embed_vidmoly.html"), finalUrl = "https://vidmoly.net/embed-8irnzzsknabi.html"),
            ),
        )
        val stream = checkNotNull(VidmolyExtractor().extract("https://aniworld.to/redirect/2", http))
        assertTrue(".m3u8" in stream.url)
        assertEquals("https://vidmoly.net/", stream.headers["Referer"])
        assertEquals(HttpDefaults.USER_AGENT, stream.headers["User-Agent"])
        assertNull(VidmolyExtractor().extract("https://aniworld.to/redirect/404", http))
    }

    @Test
    fun registryKnowsVidmoly() {
        assertNotNull(ExtractorRegistry.Default.extractor("Vidmoly"))
    }
}
