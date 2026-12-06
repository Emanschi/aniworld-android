package io.github.emanschi.aniworldandroid.core

import io.github.emanschi.aniworldandroid.core.StreamLanguage.EnglishSub
import io.github.emanschi.aniworldandroid.core.StreamLanguage.GermanDub
import io.github.emanschi.aniworldandroid.core.StreamLanguage.GermanSub
import io.github.emanschi.aniworldandroid.core.extract.ExtractedStream
import io.github.emanschi.aniworldandroid.core.extract.ExtractorRegistry
import io.github.emanschi.aniworldandroid.core.extract.StreamExtractor
import io.github.emanschi.aniworldandroid.core.http.HttpFetching
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

// Portiert aus `OrderingTests` und `LivenessTests` (ResolverTests.swift).
class StreamResolverTest {
    private val prefs = StreamPreferences.Default

    private fun hoster(name: String, language: StreamLanguage?, id: String = "") =
        HosterLink(name, language, 0, "https://aniworld.to/redirect/$name-${language?.key ?: "none"}$id")

    // Reihenfolge

    @Test
    fun prefersLanguageThenHoster() {
        val hosters = listOf(hoster("Vidoza", GermanSub), hoster("VOE", EnglishSub), hoster("Filemoon", GermanDub), hoster("VOE", GermanDub))
        val ordered = StreamResolver.orderHosters(hosters, null, prefs)
        assertEquals("VOE", ordered[0].name); assertEquals(GermanDub, ordered[0].language)
        assertEquals("Filemoon", ordered[1].name); assertEquals(GermanDub, ordered[1].language)
        assertEquals(GermanSub, ordered[2].language)
        assertEquals(EnglishSub, ordered[3].language)
    }

    @Test
    fun dropsUnknownAndUnlistedLanguages() {
        val ordered = StreamResolver.orderHosters(listOf(hoster("VOE", null), hoster("VOE", GermanDub)), null, prefs)
        assertEquals(listOf(GermanDub), ordered.map { it.language })
        val only = StreamPreferences(listOf(EnglishSub), listOf("VOE"))
        val o2 = StreamResolver.orderHosters(listOf(hoster("VOE", GermanDub), hoster("VOE", EnglishSub)), null, only)
        assertEquals(listOf(EnglishSub), o2.map { it.language })
    }

    @Test
    fun restrictsToChosenLanguage() {
        val hosters = listOf(hoster("VOE", GermanDub), hoster("Vidmoly", GermanSub), hoster("Filemoon", GermanSub), hoster("VOE", GermanSub))
        val ordered = StreamResolver.orderHosters(hosters, GermanSub, prefs)
        assertEquals(setOf(GermanSub), ordered.map { it.language }.toSet())
        assertEquals(listOf("VOE", "Vidmoly", "Filemoon"), ordered.map { it.name })
    }

    @Test
    fun availableLanguagesFollowPriority() {
        val hosters = listOf(hoster("VOE", EnglishSub), hoster("Vidmoly", GermanDub), hoster("VOE", GermanSub), hoster("Doodstream", GermanDub), hoster("VOE", null))
        assertEquals(listOf(GermanDub, GermanSub, EnglishSub), StreamResolver.availableLanguages(hosters, prefs))
        val custom = StreamPreferences(listOf(EnglishSub), emptyList())
        // Nicht aufgeführte behalten die Seitenreihenfolge.
        assertEquals(listOf(EnglishSub, GermanDub, GermanSub), StreamResolver.availableLanguages(hosters, custom))
    }

    // Erreichbarkeit

    private val master = "https://cdn/x/master.m3u8"
    private val variant = "https://cdn/x/index.m3u8?t=1"
    private val segment = "https://cdn/x/seg0.ts"

    private fun hls(segmentStatus: Int) = FakeHttp(
        mapOf(
            master to FakeHttp.ok("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nindex.m3u8?t=1\n"),
            variant to FakeHttp.ok("#EXTM3U\n#EXTINF:4,\nseg0.ts\n"),
            segment to FakeHttp.code(segmentStatus),
        ),
    )

    private fun stream(url: String) = ExtractedStream(url, mapOf("Referer" to "https://r"))

    private fun resolver(http: HttpFetching, registry: ExtractorRegistry = ExtractorRegistry.Default) = StreamResolver(http, registry)

    @Test
    fun hlsLiveWhenSegmentOk() = runTest {
        val http = hls(200)
        assertTrue(resolver(http).isLive(stream(master)))
        assertEquals(listOf(segment), http.probed)
        assertTrue(resolver(hls(206)).isLive(stream(master)))
    }

    @Test
    fun hlsDeadWhenSegment403() = runTest {
        assertFalse(resolver(hls(403)).isLive(stream(master)))
    }

    @Test
    fun deadWhenPlaylistFails() = runTest {
        assertFalse(resolver(FakeHttp(mapOf(master to FakeHttp.code(403)))).isLive(stream(master)))
    }

    @Test
    fun progressive() = runTest {
        val url = "https://cdn/video.mp4"
        assertTrue(resolver(FakeHttp(mapOf(url to FakeHttp.code(200)))).isLive(stream(url)))
        assertFalse(resolver(FakeHttp(mapOf(url to FakeHttp.code(403)))).isLive(stream(url)))
    }

    @Test
    fun networkErrorIsNotLive() = runTest {
        val http = FakeHttp().apply { failAll = true }
        assertFalse(resolver(http).isLive(stream(master)))
    }

    @Test
    fun firstEntryResolvesRelative() {
        assertEquals("https://cdn/x/index.m3u8?t=1", StreamResolver.firstEntry("#EXTM3U\n\n index.m3u8?t=1 \n", master))
        assertEquals("https://other/a.ts", StreamResolver.firstEntry("#X\nhttps://other/a.ts", master))
        assertEquals(null, StreamResolver.firstEntry("#EXTM3U\n#EXT-X-ENDLIST", master))
    }

    // Ausweichen

    private class StubExtractor(private val result: ExtractedStream?) : StreamExtractor {
        override suspend fun extract(redirectUrl: String, http: HttpFetching) = result
    }

    private fun registry(voe: ExtractedStream?, vidmoly: ExtractedStream?) =
        ExtractorRegistry(mapOf("voe" to StubExtractor(voe), "vidmoly" to StubExtractor(vidmoly)))

    @Test
    fun fallsBackToNextHosterWhenFirstIsDead() = runTest {
        val http = FakeHttp(mapOf("https://dead/seg.mp4" to FakeHttp.code(403), "https://live/seg.mp4" to FakeHttp.code(200)))
        val reg = registry(stream("https://dead/seg.mp4"), stream("https://live/seg.mp4"))
        val result = resolver(http, reg).resolve(
            listOf(hoster("VOE", GermanDub), hoster("Vidmoly", GermanDub)), GermanDub, prefs, verify = true, excluding = emptySet(),
        )
        assertEquals("Vidmoly", result.hoster)
        assertEquals("https://live/seg.mp4", result.url)
        assertEquals(GermanDub, result.language)
    }

    @Test
    fun verifyFalseSkipsCheck() = runTest {
        val http = FakeHttp()
        val result = resolver(http, registry(stream("https://dead/seg.mp4"), null)).resolve(
            listOf(hoster("VOE", GermanDub)), GermanDub, prefs, verify = false, excluding = emptySet(),
        )
        assertEquals("VOE", result.hoster)
        assertTrue(http.probed.isEmpty())
    }

    @Test
    fun excludingSkipsHosterAndNoneLeftThrows() = runTest {
        val r = resolver(FakeHttp(), registry(stream("https://a/x.mp4"), stream("https://b/x.mp4")))
        val hosters = listOf(hoster("VOE", GermanDub), hoster("Vidmoly", GermanDub))
        assertEquals("Vidmoly", r.resolve(hosters, null, prefs, verify = false, excluding = setOf("voe")).hoster)
        assertThrows<AniworldException.NoPlayableStream> {
            r.resolve(hosters, null, prefs, verify = false, excluding = setOf("VOE", "Vidmoly"))
        }
    }

    @Test
    fun extractionFailureFallsThrough() = runTest {
        val result = resolver(FakeHttp(), registry(null, stream("https://b/x.mp4"))).resolve(
            listOf(hoster("VOE", GermanDub), hoster("Vidmoly", GermanDub)), null, prefs, verify = false, excluding = emptySet(),
        )
        assertEquals("Vidmoly", result.hoster)
    }

    @Test
    fun cloudflareChallengePropagatesWhenAllHostersChallenge() = runTest {
        val challenge = object : StreamExtractor {
            override suspend fun extract(redirectUrl: String, http: HttpFetching): ExtractedStream =
                throw AniworldException.CloudflareChallenge("https://aniworld.to/r?t=abc")
        }
        val e = assertThrows<AniworldException.CloudflareChallenge> {
            resolver(FakeHttp(), ExtractorRegistry(mapOf("voe" to challenge))).resolve(
                listOf(hoster("VOE", GermanDub)), null, prefs, verify = false, excluding = emptySet(),
            )
        }
        assertEquals("https://aniworld.to/r?t=abc", e.url)
    }

    @Test
    fun resolveVerifiedDirectlyUsesExtractor() = runTest {
        val resolved = resolver(FakeHttp(), registry(stream("https://live/v.mp4"), null))
            .resolveVerified("https://voe.sx/e/abc", "VOE", GermanSub, verify = false)
        assertEquals("VOE", resolved.hoster)
        assertEquals(GermanSub, resolved.language)
        assertEquals("https://live/v.mp4", resolved.url)
        assertThrows<AniworldException.NoPlayableStream> {
            resolver(FakeHttp(), registry(null, null)).resolveVerified("https://x", "Doodstream", null, verify = false)
        }
    }
}
