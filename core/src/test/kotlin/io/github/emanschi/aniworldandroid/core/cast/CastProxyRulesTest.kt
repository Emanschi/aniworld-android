package io.github.emanschi.aniworldandroid.core.cast

import io.github.emanschi.aniworldandroid.core.cast.CastProxyRules.Range
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CastProxyRulesTest {
    private val origin = "http://192.168.1.5:4000"

    @Test
    fun encodesAndParsesTargets() {
        val source = "https://cdn.example.com/hls/a b/index.m3u8?t=1+2&x=~y"
        val url = CastProxyRules.proxyUrl(origin, "tok", "r", source)
        val path = url.removePrefix(origin)
        assertFalse(path.drop(1).substringAfter("/r/").contains("/"))
        assertEquals(CastProxyRules.Target("tok", "r", source), CastProxyRules.parseTarget(path))
        assertNull(CastProxyRules.parseTarget("/tok/r"))
        assertNull(CastProxyRules.parseTarget("/tok/r/" + CastProxyRules.encodeComponent("file:///etc/passwd")))
    }

    @Test
    fun rewritesPlaylistUris() {
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x1
            #EXT-X-MAP:URI="/init.mp4"
            #EXTINF:4.0,
            seg-1.ts
            https://other.example.com/seg-2.ts

            #EXT-X-ENDLIST
        """.trimIndent().replace("\n", "\r\n")
        val out = CastProxyRules.rewritePlaylist(playlist, "https://cdn.example.com/hls/x/index.m3u8", origin, "tok", "r")
        val lines = out.split("\n")
        assertEquals("#EXTM3U", lines[0])
        fun p(u: String) = CastProxyRules.proxyUrl(origin, "tok", "r", u)
        assertEquals("#EXT-X-KEY:METHOD=AES-128,URI=\"${p("https://cdn.example.com/hls/x/key.bin")}\",IV=0x1", lines[1])
        assertEquals("#EXT-X-MAP:URI=\"${p("https://cdn.example.com/init.mp4")}\"", lines[2])
        assertEquals(p("https://cdn.example.com/hls/x/seg-1.ts"), lines[4])
        assertEquals(p("https://other.example.com/seg-2.ts"), lines[5])
        assertEquals("", lines[6])
        assertEquals("#EXT-X-ENDLIST", lines[7])
    }

    @Test
    fun parsesRanges() {
        assertEquals(Range.Full, CastProxyRules.parseRange(null, 100))
        assertEquals(Range.Partial(0, 99), CastProxyRules.parseRange("bytes=0-", 100))
        assertEquals(Range.Partial(10, 19), CastProxyRules.parseRange("bytes=10-19", 100))
        assertEquals(Range.Partial(90, 99), CastProxyRules.parseRange("bytes=-10", 100))
        assertEquals(Range.Partial(50, 99), CastProxyRules.parseRange("bytes=50-500", 100))
        assertEquals(Range.Unsatisfiable, CastProxyRules.parseRange("bytes=100-", 100))
        assertEquals(Range.Unsatisfiable, CastProxyRules.parseRange("bytes=20-10", 100))
    }

    @Test
    fun decidesBufferingAndTypes() {
        assertTrue(CastProxyRules.shouldBuffer("application/vnd.apple.mpegurl", "https://a/x", null))
        assertTrue(CastProxyRules.shouldBuffer("text/plain", "https://a/x", 500))
        assertFalse(CastProxyRules.shouldBuffer("video/mp2t", "https://a/x.ts", 500))
        assertFalse(CastProxyRules.shouldBuffer("application/octet-stream", "https://a/x", null))
        assertEquals("application/x-mpegURL", CastProxyRules.contentType("https://a/master.m3u8?x=1"))
        assertEquals("video/mp4", CastProxyRules.contentType("https://a/video.mp4"))
        assertEquals("video/mp2t", CastProxyRules.mimeForPath("https://a/seg.ts?x"))
        assertTrue(CastProxyRules.looksLikePlaylist("﻿ #EXTM3U\n"))
        assertTrue(CastProxyRules.isPrivateIPv4("172.20.0.1"))
        assertFalse(CastProxyRules.isPrivateIPv4("8.8.8.8"))
    }

    @Test
    fun dropsUnavailableVariants() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="audio-hi.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="audio-lo.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=5000000
            1080.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1000000
            480.m3u8
        """.trimIndent()
        val cached = setOf("https://c/x/480.m3u8", "https://c/x/audio-lo.m3u8")
        val out = CastProxyRules.rewritePlaylist(master, "https://c/x/master.m3u8", origin, "t", "c") { it in cached }
        val lines = out.split("\n")
        assertEquals(4, lines.size)
        assertTrue(lines[1].contains(CastProxyRules.encodeComponent("https://c/x/audio-lo.m3u8")))
        assertEquals("#EXT-X-STREAM-INF:BANDWIDTH=1000000", lines[2])
        assertEquals(CastProxyRules.proxyUrl(origin, "t", "c", "https://c/x/480.m3u8"), lines[3])
    }
}
