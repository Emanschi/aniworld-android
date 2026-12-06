package io.github.emanschi.aniworldandroid.core.extract

import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.http.HttpDefaults
import io.github.emanschi.aniworldandroid.core.http.HttpFetching
import io.github.emanschi.aniworldandroid.core.parse.Support
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.util.Base64

/**
 * VOE (Gegenstück zu `VOEExtractor.swift`): `/redirect/<id>` leitet auf `voe.sx/e/<code>` weiter, eine
 * JS-Seite, die zu einem wechselnden Spiegel-Server springt (`window.location.href = '...'`). Der Spiegel
 * enthält den Stream in einem `<script type="application/json">["..."]</script>`-Block, verschleiert als
 *
 *     rot13 -> Füllpaare entfernen -> base64 -> jedes Zeichen um -3 -> umdrehen -> base64 -> JSON
 *
 * Das JSON enthält `source` (HLS-Master, bevorzugt) und `direct_access_url` (MP4).
 */
class VoeExtractor : StreamExtractor {
    override suspend fun extract(redirectUrl: String, http: HttpFetching): ExtractedStream? {
        var response = http.getOrNull(redirectUrl, mapOf("Referer" to Aniworld.BASE_URL)) ?: return null
        if (response.status >= 400) return null
        // Dem JS-Sprung zum Spiegel-Server folgen.
        for (bounce in 0 until MAX_BOUNCES) {
            val hop = Support.match("""window\.location\.href\s*=\s*['"]([^'"]+)['"]""", response.text) ?: break
            val next = Support.absoluteUrl(hop[1], response.url) ?: break
            val nextResponse = http.getOrNull(next, mapOf("Referer" to origin(response.url)), MIRROR_TIMEOUT_MILLIS, swallowCloudflare = true)
            if (nextResponse == null || nextResponse.status >= 400) break
            response = nextResponse
        }
        val url = parseEmbed(response.text) ?: return null
        return ExtractedStream(url, mapOf("Referer" to origin(response.url), "User-Agent" to HttpDefaults.USER_AGENT))
    }

    companion object {
        val JUNK_PAIRS = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")
        const val MAX_BOUNCES = 3

        /** VOEs Spiegel-Server sind manchmal nicht erreichbar; schnell aufgeben, damit der nächste Hoster drankommt. */
        const val MIRROR_TIMEOUT_MILLIS = 8_000L

        private val JSON_SCRIPT = Regex("""<script[^>]+type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        fun parseEmbed(html: String): String? {
            val blob = JSON_SCRIPT.find(html)?.groupValues?.get(1)?.trim() ?: return null
            val obj = decodeBlob(blob) ?: return null
            for (key in listOf("source", "direct_access_url")) {
                val value = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (!value.isNullOrEmpty() && runCatching { URI(value) }.isSuccess) return value
            }
            return null
        }

        /** Wendet die umkehrbare Verschleierung auf den JSON-Array-Block an. */
        fun decodeBlob(blob: String): JsonObject? {
            val outer = runCatching { Json.parseToJsonElement(blob) }.getOrNull() ?: return null
            val first = when (outer) {
                is JsonArray -> outer.firstOrNull() as? JsonPrimitive
                is JsonPrimitive -> outer
                else -> null
            }?.takeIf { it.isString }?.content ?: return null
            var s = rot13(first)
            for (pair in JUNK_PAIRS) s = s.replace(pair, "")
            val firstText = lenientBase64(s)?.decodeToString() ?: return null
            val shifted = buildString {
                val points = firstText.codePoints().toArray().reversedArray()
                for (cp in points) {
                    val v = cp - 3
                    if (v >= 0 && (v < 0xD800 || v > 0xDFFF)) appendCodePoint(v)
                }
            }
            val second = lenientBase64(shifted)?.decodeToString() ?: return null
            return runCatching { Json.parseToJsonElement(second) }.getOrNull() as? JsonObject
        }

        fun rot13(s: String): String = buildString(s.length) {
            for (c in s) {
                append(
                    when (c) {
                        in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
                        in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
                        else -> c
                    },
                )
            }
        }

        /** Wie Pythons `b64decode`: ignoriert Zeichen außerhalb des Alphabets, fehlendes Padding ist ok. */
        fun lenientBase64(s: String): ByteArray? {
            val cleaned = StringBuilder(s.filter { it in BASE64_ALPHABET })
            if (cleaned.isEmpty()) return null
            while (cleaned.length % 4 != 0) cleaned.append('=')
            return runCatching { Base64.getDecoder().decode(cleaned.toString()) }.getOrNull()
        }

        /** `scheme://host[:port]` einer Adresse. */
        fun origin(url: String): String {
            val uri = runCatching { URI(url) }.getOrNull() ?: return ""
            val scheme = uri.scheme ?: return ""
            val host = uri.host ?: return ""
            return if (uri.port != -1) "$scheme://$host:${uri.port}" else "$scheme://$host"
        }
    }
}
