package io.github.emanschi.aniworldandroid.core.extract

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import io.github.emanschi.aniworldandroid.core.http.HttpFetching

/**
 * Vidmoly (Gegenstück zu `VidmolyExtractor.swift`): `/redirect/<id>` landet auf einer Einbettungsseite,
 * deren jwplayer-Aufruf `sources: [{ file: 'https://.../master.m3u8?...' }]` enthält.
 */
class VidmolyExtractor : StreamExtractor {
    override suspend fun extract(redirectUrl: String, http: HttpFetching): ExtractedStream? {
        val response = http.getOrNull(redirectUrl, mapOf("Referer" to Aniworld.BASE_URL)) ?: return null
        if (response.status >= 400) return null
        val url = parseEmbed(response.text) ?: return null
        return ExtractedStream(
            url,
            mapOf("Referer" to VoeExtractor.origin(response.url) + "/", "User-Agent" to HttpDefaults.USER_AGENT),
        )
    }

    companion object {
        private val SOURCE = Regex("""sources\s*:\s*\[\s*\{\s*file\s*:\s*["']([^"']+)["']""")

        fun parseEmbed(html: String): String? = SOURCE.find(html)?.groupValues?.get(1)
    }
}
