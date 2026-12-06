package io.github.emanschi.aniworldandroid.core.extract

import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.FakeHttp
import io.github.emanschi.aniworldandroid.core.Fixture
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import io.github.emanschi.aniworldandroid.core.http.HttpFetching
import io.github.emanschi.aniworldandroid.core.http.HttpRequest
import io.github.emanschi.aniworldandroid.core.http.HttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Base64

// Portiert aus `ExtractorTests` (ResolverTests.swift), VOE-Teil.
class VoeExtractorTest {
    @Test
    fun parseEmbedYieldsHls() {
        val url = checkNotNull(VoeExtractor.parseEmbed(Fixture.text("voe_mirror.html")))
        assertTrue(url.startsWith("https://"), url)
        assertTrue(".m3u8" in url, url)
    }

    @Test
    fun parseEmbedHandlesJunk() {
        assertNull(VoeExtractor.parseEmbed("<html>no json here</html>"))
        assertNull(VoeExtractor.parseEmbed("""<script type="application/json">["not-base64"]</script>"""))
        assertNull(VoeExtractor.lenientBase64("!!!"))
    }

    @Test
    fun fallsBackToDirectAccessUrl() {
        // {"direct_access_url": ...} mit der umgekehrten Verschleierung verpacken.
        val json = """{"direct_access_url":"https://cdn.example/v.mp4"}"""
        val b1 = Base64.getEncoder().encodeToString(json.encodeToByteArray())
        val shifted = b1.reversed().map { it + 3 }.joinToString("")
        val outer = VoeExtractor.rot13(Base64.getEncoder().encodeToString(shifted.encodeToByteArray()))
        val blob = JsonArray(listOf(JsonPrimitive(outer))).toString()
        assertEquals(
            "https://cdn.example/v.mp4",
            VoeExtractor.parseEmbed("""<script type="application/json">$blob</script>"""),
        )
    }

    @Test
    fun bounceFollowsMirror() = runTest {
        val http = FakeHttp(
            mapOf(
                "https://aniworld.to/redirect/1" to
                    FakeHttp.Canned(200, Fixture.text("voe_embed.html"), finalUrl = "https://voe.sx/e/yda8qozrvf1c"),
                "https://juliewomanwish.com/e/yda8qozrvf1c" to FakeHttp.ok(Fixture.text("voe_mirror.html")),
            ),
        )
        val stream = checkNotNull(VoeExtractor().extract("https://aniworld.to/redirect/1", http))
        assertTrue(".m3u8" in stream.url)
        assertEquals("https://juliewomanwish.com", stream.headers["Referer"])
        assertEquals(HttpDefaults.USER_AGENT, stream.headers["User-Agent"])
        assertEquals(listOf("https://aniworld.to/redirect/1", "https://juliewomanwish.com/e/yda8qozrvf1c"), http.requested)
    }

    @Test
    fun failuresYieldNullButCloudflareIsThrown() = runTest {
        assertNull(VoeExtractor().extract("https://aniworld.to/redirect/x", FakeHttp()))
        val offline = FakeHttp().apply { failAll = true }
        assertNull(VoeExtractor().extract("https://aniworld.to/redirect/x", offline))
        val gate = object : HttpFetching {
            override suspend fun send(request: HttpRequest): HttpResponse =
                throw AniworldException.CloudflareChallenge(request.url)
            override suspend fun probeStatus(request: HttpRequest) = 403
        }
        assertThrows<AniworldException.CloudflareChallenge> {
            VoeExtractor().extract("https://aniworld.to/r?t=abc", gate)
        }
    }

    @Test
    fun origin() {
        assertEquals("https://juliewomanwish.com", VoeExtractor.origin("https://juliewomanwish.com/e/abc?x=1"))
        assertEquals("http://localhost:8080", VoeExtractor.origin("http://localhost:8080/a"))
        assertEquals("", VoeExtractor.origin("kein url"))
    }

    @Test
    fun registryIsCaseInsensitive() {
        assertNotNull(ExtractorRegistry.Default.extractor("VOE"))
        assertNotNull(ExtractorRegistry.Default.extractor(" voe "))
        assertNull(ExtractorRegistry.Default.extractor("Doodstream"))
    }
}
