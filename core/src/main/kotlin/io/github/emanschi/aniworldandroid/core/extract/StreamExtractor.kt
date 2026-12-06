package io.github.emanschi.aniworldandroid.core.extract

import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.http.HttpFetching
import io.github.emanschi.aniworldandroid.core.http.HttpResponse
import kotlinx.coroutines.CancellationException
import java.io.IOException

/** Eine Stream-Adresse samt den Headern, die das CDN erwartet. */
data class ExtractedStream(val url: String, val headers: Map<String, String>)

/**
 * Löst den `/r?t=...`- bzw. `/redirect/<id>`-Link eines Hosters zu einem abspielbaren Stream auf
 * (Gegenstück zu `StreamExtractor.swift`). Liefert null, wenn das nicht klappt, damit der Resolver den
 * nächsten Hoster probiert; wirft [AniworldException.CloudflareChallenge], wenn eine Prüfung verlangt wird.
 */
interface StreamExtractor {
    suspend fun extract(redirectUrl: String, http: HttpFetching): ExtractedStream?
}

/** Extraktoren nach Hoster-Namen (klein geschrieben). Ein neuer Hoster ist ein neuer Eintrag. */
class ExtractorRegistry(val extractors: Map<String, StreamExtractor>) {
    fun extractor(hosterName: String): StreamExtractor? = extractors[hosterName.trim().lowercase()]

    companion object {
        val Default = ExtractorRegistry(
            mapOf(
                "voe" to VoeExtractor(),
                "vidmoly" to VidmolyExtractor(),
            ),
        )
    }
}

/**
 * GET, bei dem Netz- und andere Fehler zu null werden. Die Cloudflare-Prüfung geht als Fehler durch,
 * außer `swallowCloudflare` ist gesetzt; Abbrüche der Coroutine bleiben Abbrüche.
 */
internal suspend fun HttpFetching.getOrNull(
    url: String,
    headers: Map<String, String> = emptyMap(),
    timeoutMillis: Long? = null,
    swallowCloudflare: Boolean = false,
): HttpResponse? =
    try {
        get(url, headers, timeoutMillis)
    } catch (e: CancellationException) {
        throw e
    } catch (e: AniworldException.CloudflareChallenge) {
        if (swallowCloudflare) null else throw e
    } catch (_: AniworldException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null // ungültige Adresse
    }
