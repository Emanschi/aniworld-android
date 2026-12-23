package io.github.emanschi.aniworldandroid.cast

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import io.github.emanschi.aniworldandroid.core.cast.CastProxyRules
import io.github.emanschi.aniworldandroid.core.cast.CastProxyRules.Range
import io.github.emanschi.aniworldandroid.download.DownloadRepository
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Kleiner HTTP/1.1-Server auf der WLAN-Adresse des Handys, der Streams an Cast-Empfänger weiterreicht
 * (Gegenstück zu `CastStreamProxy.swift`). Ein Chromecast kann keine eigenen Header (Referer/User-Agent
 * für VOE und Vidmoly) senden und nicht auf den App-Speicher zugreifen, deshalb liefert das Handy:
 *
 * - aus dem Netz: `/<token>/r/<URL>` mit den für `<token>` gespeicherten Headern,
 * - aus den Downloads: `/<token>/c/<URL>` direkt aus dem Download-Cache (nur geladene Varianten).
 *
 * HLS-Playlists werden so umgeschrieben, dass alle Unter-Playlists, Segmente und Schlüssel ebenfalls
 * über den Proxy laufen. Pro Verbindung genau eine Anfrage (`Connection: close`).
 */
@OptIn(UnstableApi::class)
class CastStreamProxy(private val downloads: DownloadRepository) {
    private sealed interface Entry {
        data class Remote(val headers: Map<String, String>) : Entry
        data object Cached : Entry
    }

    /** Wird für jeden geladenen Block aus dem Netz aufgerufen (Statistik: Datenverbrauch beim Casten). */
    @Volatile var onUpstreamBytes: ((Int) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val entries = ConcurrentHashMap<String, Entry>()
    private val tokenOrder = ArrayDeque<String>()
    private val workers = Executors.newCachedThreadPool { Thread(it, "cast-proxy").apply { isDaemon = true } }
    private val openSockets = ConcurrentHashMap.newKeySet<Socket>()

    @Volatile private var server: ServerSocket? = null

    // ---- Lebenszyklus ----

    /** Startet den Server auf einem freien Port, falls nötig. Mehrfach aufrufbar. */
    @Synchronized
    fun start() {
        if (server?.isClosed == false) return
        val socket = ServerSocket(0, 50, InetAddress.getByName("0.0.0.0"))
        server = socket
        workers.execute { acceptLoop(socket) }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        openSockets.forEach { runCatching { it.close() } }
        openSockets.clear()
        synchronized(tokenOrder) { tokenOrder.clear() }
        entries.clear()
    }

    // ---- Öffentliche Adressen ----

    /** „http://<ip>:<port>“ des laufenden Servers, null ohne WLAN oder wenn er steht. */
    val origin: String?
        get() {
            val port = server?.takeIf { !it.isClosed }?.localPort ?: return null
            return wifiIPv4Address()?.let { "http://$it:$port" }
        }

    /**
     * WLAN-Adresse, die der Empfänger für [source] abrufen kann. [cached] = aus den Downloads.
     * `null` ohne WLAN-IPv4-Adresse oder wenn der Server nicht läuft.
     */
    fun publicUrl(source: String, headers: Map<String, String>, cached: Boolean): String? {
        val origin = origin ?: return null
        if (!CastProxyRules.isHttp(source)) return null
        val token = register(if (cached) Entry.Cached else Entry.Remote(headers))
        val kind = if (cached) CastProxyRules.KIND_CACHED else CastProxyRules.KIND_REMOTE
        return CastProxyRules.proxyUrl(origin, token, kind, source)
    }

    private fun register(entry: Entry): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        entries[token] = entry
        synchronized(tokenOrder) {
            tokenOrder.addLast(token)
            while (tokenOrder.size > MAX_TOKENS) entries.remove(tokenOrder.removeFirst())
        }
        return token
    }

    // ---- Verbindungen ----

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val connection = try {
                socket.accept()
            } catch (e: IOException) {
                break
            }
            openSockets += connection
            workers.execute {
                try {
                    connection.soTimeout = 30_000
                    Exchange(connection).run()
                } catch (_: Exception) {
                    // Verbindung abgebrochen (Empfänger hat gespult oder gestoppt).
                } finally {
                    openSockets -= connection
                    runCatching { connection.close() }
                }
            }
        }
    }

    /** Genau eine Anfrage auf einer Verbindung. */
    private inner class Exchange(socket: Socket) {
        private val input = BufferedInputStream(socket.getInputStream())
        private val output: OutputStream = socket.getOutputStream().buffered(64 * 1024)
        private var isHead = false
        private var range: String? = null
        private var origin = ""

        fun run() {
            val head = readHead() ?: return
            val lines = head.split("\r\n")
            val parts = lines.first().split(" ")
            if (parts.size < 2) return simple(400, "Bad Request")
            val method = parts[0].uppercase()
            val headers = lines.drop(1).mapNotNull { line ->
                val colon = line.indexOf(':').takeIf { it > 0 } ?: return@mapNotNull null
                line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
            }.toMap()
            if (method == "OPTIONS") {
                // CORS-Vorabanfrage der Empfänger-Webseite.
                return simple(
                    204, "",
                    listOf(
                        "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS",
                        "Access-Control-Allow-Headers" to "Range, Content-Type",
                        "Access-Control-Max-Age" to "86400",
                    ),
                )
            }
            if (method != "GET" && method != "HEAD") return simple(405, "Method Not Allowed", listOf("Allow" to "GET, HEAD, OPTIONS"))
            isHead = method == "HEAD"
            range = headers["range"]
            origin = "http://" + (headers["host"] ?: "localhost")
            val target = CastProxyRules.parseTarget(parts[1]) ?: return simple(404, "Not Found")
            when (val entry = entries[target.token]) {
                is Entry.Remote ->
                    if (target.kind == CastProxyRules.KIND_REMOTE) remote(target.token, target.source, entry.headers) else simple(404, "Not Found")
                Entry.Cached ->
                    if (target.kind == CastProxyRules.KIND_CACHED) cached(target.token, target.source) else simple(404, "Not Found")
                null -> simple(404, "Not Found")
            }
        }

        private fun readHead(): String? {
            val buffer = ByteArrayOutputStream()
            var matched = 0
            while (buffer.size() < 64 * 1024) {
                val b = try { input.read() } catch (e: SocketTimeoutException) { return null }
                if (b < 0) return null
                buffer.write(b)
                matched = when {
                    b == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                    b == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                    else -> 0
                }
                if (matched == 4) return buffer.toString(Charsets.ISO_8859_1.name()).removeSuffix("\r\n\r\n")
            }
            return null
        }

        // ---- Aus dem Netz ----

        private fun remote(token: String, url: String, stored: Map<String, String>) {
            val request = Request.Builder().url(url).apply {
                if (isHead) head()
                stored.forEach { (name, value) -> header(name, value) }
                range?.let { header("Range", it) }
                // Keine transparente Dekomprimierung, damit Content-Length stimmt.
                header("Accept-Encoding", "identity")
            }.build()
            val response = try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                return simple(502, "Bad Gateway")
            }
            response.use { relay(it, token) }
        }

        private fun relay(response: Response, token: String) {
            val finalUrl = response.request.url.toString()
            val mime = response.header("Content-Type")
            val length = response.header("Content-Length")?.toLongOrNull()
            val body = response.body
            if (!isHead && response.code in 200..299 && CastProxyRules.shouldBuffer(mime, finalUrl, length)) {
                val bytes = readLimited(body.byteStream(), 8L * CastProxyRules.MAX_BUFFERED_BODY) ?: return simple(502, "Bad Gateway")
                onUpstreamBytes?.invoke(bytes.size)
                val text = bytes.toString(Charsets.UTF_8)
                if (response.code == 200 && CastProxyRules.looksLikePlaylist(text)) {
                    return playlist(CastProxyRules.rewritePlaylist(text, finalUrl, origin, token, CastProxyRules.KIND_REMOTE))
                }
                // Keine Playlist: unverändert durchreichen.
                writeHead(response.code, passthrough(response, finalUrl, bytes.size.toLong()))
                output.write(bytes)
                output.flush()
                return
            }
            val declaredPlaylist = CastProxyRules.isDeclaredPlaylist(mime, finalUrl)
            // Eine umgeschriebene Playlist ist anders lang, deshalb ohne Länge bei HEAD.
            var headers = passthrough(response, finalUrl, if (declaredPlaylist && isHead) null else length)
            if (declaredPlaylist) headers = headers.filter { it.first != "Content-Type" } + ("Content-Type" to CastProxyRules.PLAYLIST_MIME)
            writeHead(response.code, headers)
            if (!isHead) {
                val stream = body.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    onUpstreamBytes?.invoke(read)
                    output.write(buffer, 0, read)
                }
            }
            output.flush()
        }

        private fun passthrough(response: Response, url: String, contentLength: Long?): List<Pair<String, String>> = buildList {
            add("Content-Type" to (response.header("Content-Type") ?: CastProxyRules.mimeForPath(url)))
            contentLength?.let { add("Content-Length" to it.toString()) }
            response.header("Content-Range")?.let { add("Content-Range" to it) }
            response.header("Accept-Ranges")?.let { add("Accept-Ranges" to it) }
        }

        // ---- Aus den Downloads ----

        private fun cached(token: String, url: String) {
            if (!downloads.isCached(url)) return simple(404, "Not Found")
            val size = downloads.cachedLength(url)
            val isPlaylist = CastProxyRules.mimeForPath(url) == CastProxyRules.PLAYLIST_MIME ||
                (size != null && size <= CastProxyRules.MAX_BUFFERED_BODY && readCached(url, 0, 16)?.let {
                    CastProxyRules.looksLikePlaylist(it.toString(Charsets.UTF_8))
                } == true)
            if (isPlaylist) {
                val bytes = readCached(url, 0, C.LENGTH_UNSET.toLong()) ?: return simple(404, "Not Found")
                val text = bytes.toString(Charsets.UTF_8)
                return playlist(
                    CastProxyRules.rewritePlaylist(text, url, origin, token, CastProxyRules.KIND_CACHED) { downloads.isCached(it) },
                )
            }
            if (size == null) return simple(404, "Not Found")
            val headers = mutableListOf("Content-Type" to CastProxyRules.mimeForPath(url), "Accept-Ranges" to "bytes")
            var status = 200
            var start = 0L
            var length = size
            when (val r = CastProxyRules.parseRange(range, size)) {
                Range.Full -> Unit
                is Range.Partial -> {
                    status = 206
                    start = r.first
                    length = r.length
                    headers += "Content-Range" to "bytes ${r.first}-${r.last}/$size"
                }
                Range.Unsatisfiable -> return simple(416, "Range Not Satisfiable", listOf("Content-Range" to "bytes */$size"))
            }
            headers += "Content-Length" to length.toString()
            writeHead(status, headers)
            if (!isHead && length > 0) {
                val source = downloads.cachedDataSource()
                try {
                    source.open(DataSpec.Builder().setUri(Uri.parse(url)).setPosition(start).setLength(length).build())
                    val buffer = ByteArray(FILE_CHUNK)
                    var remaining = length
                    while (remaining > 0) {
                        val read = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read == C.RESULT_END_OF_INPUT) break
                        output.write(buffer, 0, read)
                        remaining -= read
                    }
                } finally {
                    runCatching { source.close() }
                }
            }
            output.flush()
        }

        private fun readCached(url: String, position: Long, length: Long): ByteArray? {
            val source = downloads.cachedDataSource()
            return try {
                source.open(DataSpec.Builder().setUri(Uri.parse(url)).setPosition(position).setLength(length).build())
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (out.size() <= 8 * CastProxyRules.MAX_BUFFERED_BODY) {
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == C.RESULT_END_OF_INPUT) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } catch (e: IOException) {
                null
            } finally {
                runCatching { source.close() }
            }
        }

        // ---- Senden ----

        private fun playlist(text: String) {
            val body = text.toByteArray(Charsets.UTF_8)
            writeHead(
                200,
                listOf(
                    "Content-Type" to CastProxyRules.PLAYLIST_MIME,
                    "Content-Length" to body.size.toString(),
                    "Cache-Control" to "no-store",
                ),
            )
            if (!isHead) output.write(body)
            output.flush()
        }

        private fun simple(status: Int, text: String, extra: List<Pair<String, String>> = emptyList()) {
            val body = text.toByteArray(Charsets.UTF_8)
            writeHead(status, listOf("Content-Type" to "text/plain; charset=utf-8", "Content-Length" to body.size.toString()) + extra)
            if (!isHead) output.write(body)
            output.flush()
        }

        private fun writeHead(status: Int, headers: List<Pair<String, String>>) {
            val text = buildString {
                append("HTTP/1.1 ").append(status).append(' ').append(REASONS[status] ?: "Status").append("\r\n")
                headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(text.toByteArray(Charsets.ISO_8859_1))
        }

        private fun readLimited(stream: InputStream, limit: Long): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) return out.toByteArray()
                out.write(buffer, 0, read)
                if (out.size() > limit) return null
            }
        }
    }

    companion object {
        private const val MAX_TOKENS = 64
        private const val FILE_CHUNK = 512 * 1024

        private val REASONS = mapOf(
            200 to "OK", 204 to "No Content", 206 to "Partial Content", 400 to "Bad Request",
            403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed",
            416 to "Range Not Satisfiable", 500 to "Internal Server Error", 502 to "Bad Gateway",
        )

        /** WLAN-IPv4-Adresse: bevorzugt `wlan*`, sonst eine andere private IPv4 (z. B. Hotspot). */
        fun wifiIPv4Address(): String? {
            val candidates = runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { nif -> nif.inetAddresses.toList().filterIsInstance<Inet4Address>().map { nif.name to it.hostAddress } }
                .mapNotNull { (name, ip) -> ip?.let { name to it } }
            return candidates.firstOrNull { it.first.startsWith("wlan") }?.second
                ?: candidates.firstOrNull { CastProxyRules.isPrivateIPv4(it.second) }?.second
        }
    }
}
