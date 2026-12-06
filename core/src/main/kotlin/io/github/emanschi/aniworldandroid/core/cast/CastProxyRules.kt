package io.github.emanschi.aniworldandroid.core.cast

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Regeln des Stream-Proxys für Cast (Gegenstück zu den Hilfsfunktionen in `CastStreamProxy.swift`):
 * URL-Schema, Umschreiben von HLS-Playlists, Range-Header und Content-Types. Ohne Netzwerk.
 *
 * URL-Schema: `http://<ip>:<port>/<token>/<art>/<prozentkodierte absolute Quell-URL>`, wobei
 * `<art>` = `r` (aus dem Netz mit gespeicherten Headern) oder `c` (aus dem Download-Cache).
 */
object CastProxyRules {
    const val KIND_REMOTE = "r"
    const val KIND_CACHED = "c"

    /** Größte Playlist, die zum Umschreiben gepuffert wird. */
    const val MAX_BUFFERED_BODY = 2 * 1024 * 1024

    const val HLS_CONTENT_TYPE = "application/x-mpegURL"
    const val PLAYLIST_MIME = "application/vnd.apple.mpegurl"

    /** Prozentkodiert alles außer den „unreserved“ Zeichen (also auch `/` und `:`). */
    fun encodeComponent(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20").replace("%7E", "~").replace("*", "%2A")

    fun decodeComponent(value: String): String? =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8) }.getOrNull()

    fun proxyUrl(origin: String, token: String, kind: String, source: String) =
        "$origin/$token/$kind/${encodeComponent(source)}"

    /** Ziel einer Anfrage an den Proxy. */
    data class Target(val token: String, val kind: String, val source: String)

    /** Zerlegt den Pfad einer Anfrage; `null`, wenn er nicht zum Schema passt. */
    fun parseTarget(path: String): Target? {
        val clean = path.substringBefore('?')
        if (!clean.startsWith("/")) return null
        val parts = clean.drop(1).split("/", limit = 3)
        if (parts.size != 3 || parts[0].isEmpty()) return null
        val source = decodeComponent(parts[2]) ?: return null
        if (!isHttp(source)) return null
        return Target(parts[0], parts[1], source)
    }

    fun isHttp(url: String): Boolean {
        val scheme = url.substringBefore(':', "").lowercase()
        return scheme == "http" || scheme == "https"
    }

    /** „application/x-mpegURL“ für HLS, sonst „video/mp4“ (für das LOAD an den Fernseher). */
    fun contentType(url: String): String =
        if (url.substringBefore('?').lowercase().contains(".m3u8")) HLS_CONTENT_TYPE else "video/mp4"

    fun mimeForPath(url: String): String = when (url.substringBefore('?').substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v", "m4s", "fmp4", "cmfv", "cmfa", "m4a" -> "video/mp4"
        "ts" -> "video/mp2t"
        "m3u8" -> PLAYLIST_MIME
        "aac" -> "audio/aac"
        "vtt" -> "text/vtt"
        else -> "application/octet-stream"
    }

    fun looksLikePlaylist(text: String): Boolean = text.trimStart('﻿', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")

    fun isDeclaredPlaylist(mime: String?, url: String): Boolean =
        mime.orEmpty().lowercase().contains("mpegurl") || url.substringBefore('?').lowercase().endsWith(".m3u8")

    /** Ob eine Antwort zum Umschreiben gepuffert werden soll (Playlists, auch falsch deklarierte). */
    fun shouldBuffer(mime: String?, url: String, contentLength: Long?): Boolean {
        if (isDeclaredPlaylist(mime, url)) return true
        val m = mime.orEmpty().lowercase()
        val sniffable = m.isEmpty() || m.startsWith("text/") || m == "application/octet-stream"
        return sniffable && contentLength != null && contentLength in 0..MAX_BUFFERED_BODY.toLong()
    }

    /**
     * Schreibt alle URIs einer HLS-Playlist so um, dass sie wieder über den Proxy laufen.
     * Mit [available] werden Varianten (`#EXT-X-STREAM-INF` + URI) und Tonspuren (`#EXT-X-MEDIA`)
     * weggelassen, deren absolute URL nicht verfügbar ist (Download mit nur einer Qualität).
     */
    fun rewritePlaylist(
        text: String,
        base: String,
        origin: String,
        token: String,
        kind: String,
        available: ((String) -> Boolean)? = null,
    ): String {
        val baseUri = runCatching { URI(base) }.getOrNull()
        fun absolute(reference: String): String? {
            val trimmed = reference.trim()
            if (trimmed.isEmpty()) return null
            return runCatching { baseUri?.resolve(URI(trimmed))?.toString() ?: URI(trimmed).toString() }.getOrNull()
                ?.takeIf { isHttp(it) }
        }
        fun proxied(reference: String): String =
            absolute(reference)?.let { proxyUrl(origin, token, kind, it) } ?: reference
        fun missing(reference: String) = available != null && absolute(reference)?.let(available) == false

        val out = mutableListOf<String>()
        for (raw in text.split("\n")) {
            val line = raw.trimEnd('\r')
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> out += line
                trimmed.startsWith("#") -> {
                    if (trimmed.startsWith("#EXT-X-MEDIA:") &&
                        URI_ATTRIBUTE.find(line)?.let { missing(it.groupValues[1]) } == true
                    ) continue
                    out += URI_ATTRIBUTE.replace(line) { "URI=\"${proxied(it.groupValues[1])}\"" }
                }
                else -> {
                    if (missing(trimmed)) {
                        // Die zugehörige #EXT-X-STREAM-INF-Zeile steht direkt davor.
                        if (out.lastOrNull()?.trim()?.startsWith("#EXT-X-STREAM-INF") == true) out.removeAt(out.lastIndex)
                        continue
                    }
                    out += proxied(trimmed)
                }
            }
        }
        return out.joinToString("\n")
    }

    private val URI_ATTRIBUTE = Regex("URI=\"([^\"]*)\"")

    sealed interface Range {
        data object Full : Range
        data class Partial(val first: Long, val last: Long) : Range {
            val length get() = last - first + 1
        }
        data object Unsatisfiable : Range
    }

    /** Wertet einen `Range`-Header für eine Datei der Größe [size] aus (nur der erste Bereich). */
    fun parseRange(header: String?, size: Long): Range {
        if (header == null || !header.lowercase().startsWith("bytes=")) return Range.Full
        val spec = header.substring(6).split(",").first()
        val parts = spec.split("-", limit = 2).map { it.trim() }
        if (parts.size != 2) return Range.Full
        if (size <= 0) return Range.Unsatisfiable
        if (parts[0].isEmpty()) {
            val suffix = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return Range.Unsatisfiable
            return Range.Partial((size - suffix).coerceAtLeast(0), size - 1)
        }
        val first = parts[0].toLongOrNull()?.takeIf { it in 0 until size } ?: return Range.Unsatisfiable
        val last = if (parts[1].isEmpty()) size - 1 else {
            val requested = parts[1].toLongOrNull()?.takeIf { it >= first } ?: return Range.Unsatisfiable
            minOf(requested, size - 1)
        }
        return Range.Partial(first, last)
    }

    fun isPrivateIPv4(address: String): Boolean {
        val p = address.split(".").mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }
}
