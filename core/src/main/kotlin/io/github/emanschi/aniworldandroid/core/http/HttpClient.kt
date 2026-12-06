package io.github.emanschi.aniworldandroid.core.http

import io.github.emanschi.aniworldandroid.core.AniworldException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

// Gegenstück zu `HTTPClient.swift` im iOS-Repo.

/** Eine Anfrage an den Transport. `timeoutMillis` kann die Standard-Zeit nur verkürzen. */
class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
    val timeoutMillis: Long? = null,
) {
    val host: String get() = runCatching { URI(url).host }.getOrNull().orEmpty()
}

/** Eine abgeschlossene Antwort. `url` ist die Adresse nach Weiterleitungen, Header-Namen sind klein geschrieben. */
class HttpResponse(
    val body: ByteArray,
    val status: Int,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
) {
    val text: String get() = body.decodeToString()
}

/** Minimaler Transport für Client, Extraktoren und Stream-Prüfung. Tests setzen Attrappen ein. */
interface HttpFetching {
    /** Führt die Anfrage aus und liefert die Antwort, egal mit welchem Status. */
    suspend fun send(request: HttpRequest): HttpResponse

    /** Liefert nur den Status, ohne den Inhalt herunterzuladen. */
    suspend fun probeStatus(request: HttpRequest): Int

    /** GET mit optionalen Headern und optional kürzerer Zeitgrenze (für Spiegel-Server, die manchmal nie antworten). */
    suspend fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMillis: Long? = null): HttpResponse =
        send(HttpRequest(url, headers = headers, timeoutMillis = timeoutMillis))
}

/** Hält pro Host einen Mindestabstand zwischen Anfragen ein, damit die Seite nicht überlastet wird. */
class RequestThrottle(
    private val gap: Duration = 400.milliseconds,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    private val mutex = Mutex()
    private val nextSlot = mutableMapOf<String, kotlin.time.ComparableTimeMark>()

    suspend fun wait(host: String) {
        val waitFor = mutex.withLock {
            val now = timeSource.markNow()
            val slot = nextSlot[host]?.takeIf { it > now } ?: now
            nextSlot[host] = slot + gap
            slot - now
        }
        if (waitFor.isPositive()) delay(waitFor)
    }
}

/** Transport mit Drosselung, Wiederholung mit Wartezeit bei 429/5xx und Netzfehlern sowie Cloudflare-Erkennung. */
class HttpClient(
    private val transport: HttpFetching = OkHttpTransport(),
    private val throttle: RequestThrottle = RequestThrottle(),
    private val backoffScale: Double = 1.0,
) : HttpFetching {

    /** Gleicher Transport und gleiches Wiederholungsverhalten, aber eigene Drosselung (z. B. kürzer beim Blättern). */
    fun withThrottle(throttle: RequestThrottle) = HttpClient(transport, throttle, backoffScale)

    override suspend fun send(request: HttpRequest): HttpResponse {
        var attempt = 0
        while (true) {
            throttle.wait(request.host)
            val response = try {
                transport.send(request)
            } catch (e: IOException) {
                if (attempt < MAX_RETRIES && isTransient(e) && !isQuickProbe(request, e)) {
                    backoff(attempt, retryAfter = null)
                    attempt++
                    continue
                }
                throw e
            }
            if (looksLikeCloudflare(response)) throw AniworldException.CloudflareChallenge(response.url)
            if (response.status in RETRY_STATUSES && attempt < MAX_RETRIES) {
                backoff(attempt, response.headers["retry-after"]?.toDoubleOrNull())
                attempt++
                continue
            }
            return response
        }
    }

    override suspend fun probeStatus(request: HttpRequest): Int = transport.probeStatus(request)

    /** GET, das den Text liefert; wirft [AniworldException.Http] ab Status 400. */
    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val response = get(url, headers)
        if (response.status >= 400) throw AniworldException.Http(response.status, response.url)
        return response.text
    }

    private suspend fun backoff(attempt: Int, retryAfter: Double?) {
        var base = retryAfter ?: (BACKOFF_FACTOR * 2.0.pow(attempt))
        if (!base.isFinite()) base = BACKOFF_FACTOR * 2.0.pow(attempt)
        val seconds = base.coerceIn(0.0, 10.0) * backoffScale
        delay((seconds * 1000).toLong())
    }

    companion object {
        const val MAX_RETRIES = 3
        const val BACKOFF_FACTOR = 0.6
        private val RETRY_STATUSES = setOf(429, 500, 502, 503, 504)

        /**
         * Eine Anfrage mit verkürzter Zeitgrenze (Sprung zu einem Spiegel-Server), die in die Zeitgrenze lief,
         * wird nicht wiederholt: Der Server ist weg, und eine Wiederholung würde nur den Wechsel zum
         * nächsten Hoster verzögern.
         */
        fun isQuickProbe(request: HttpRequest, error: IOException): Boolean =
            isTimeout(error) && (request.timeoutMillis ?: Long.MAX_VALUE) < OkHttpTransport.TIMEOUT_MILLIS

        private fun isTimeout(e: IOException) =
            e is SocketTimeoutException || (e is InterruptedIOException && e.message == "timeout")

        private fun isTransient(e: IOException) =
            isTimeout(e) || e is ConnectException || e is UnknownHostException ||
                e.message?.contains("unexpected end of stream", ignoreCase = true) == true ||
                e.message?.contains("connection reset", ignoreCase = true) == true

        fun looksLikeCloudflare(response: HttpResponse): Boolean {
            val body = response.text.take(4000).lowercase()
            val path = runCatching { URI(response.url).path }.getOrNull()
            if (path == "/r" && ("'framebridge'" in body || "\"framebridge\"" in body)) return true
            if (response.status != 403 && response.status != 503) return false
            if ("cloudflare" !in response.headers["server"].orEmpty().lowercase()) return false
            return listOf("just a moment", "cf-chl", "challenge-platform", "cf-browser-verification").any { it in body }
        }
    }
}
