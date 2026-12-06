package io.github.emanschi.aniworldandroid.core.http

import io.github.emanschi.aniworldandroid.core.AniworldException
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.SocketTimeoutException
import kotlin.time.Duration

class HttpClientTest {
    private fun client(transport: HttpFetching) =
        HttpClient(transport, RequestThrottle(Duration.ZERO), backoffScale = 0.0)

    /** Liefert nacheinander die angegebenen Status (der letzte bleibt stehen). */
    private class Flaky(private val statuses: List<Int>) : HttpFetching {
        var calls = 0
        override suspend fun send(request: HttpRequest): HttpResponse {
            calls++
            return HttpResponse("ok".encodeToByteArray(), statuses[minOf(calls, statuses.size) - 1], request.url)
        }
        override suspend fun probeStatus(request: HttpRequest) = 200
    }

    private class TimingOut : HttpFetching {
        var calls = 0
        override suspend fun send(request: HttpRequest): HttpResponse {
            calls++
            throw SocketTimeoutException("timeout")
        }
        override suspend fun probeStatus(request: HttpRequest) = 200
    }

    @Test
    fun retriesOn5xxThenSucceeds() = runTest {
        val transport = Flaky(listOf(503, 429, 200))
        assertEquals("ok", client(transport).getText("https://aniworld.to/x"))
        assertEquals(3, transport.calls)
    }

    @Test
    fun shortTimeoutRequestIsNotRetried() = runTest {
        val quick = TimingOut()
        runCatching { client(quick).get("https://mirror.example/e/x", timeoutMillis = 5_000) }
        assertEquals(1, quick.calls)

        val normal = TimingOut()
        runCatching { client(normal).get("https://mirror.example/e/x") }
        assertEquals(HttpClient.MAX_RETRIES + 1, normal.calls)
    }

    @Test
    fun throwsHttpErrorForPersistent404() = runTest {
        val error = assertThrows<AniworldException.Http> { client(Flaky(listOf(404))).getText("https://aniworld.to/x") }
        assertEquals(404, error.status)
        assertEquals("https://aniworld.to/x", error.url)
    }

    @Test
    fun cloudflareDetection() {
        val body = "<title>Just a moment...</title>".encodeToByteArray()
        val challenge = HttpResponse(body, 403, "https://aniworld.to", mapOf("server" to "cloudflare"))
        assertTrue(HttpClient.looksLikeCloudflare(challenge))
        assertFalse(HttpClient.looksLikeCloudflare(HttpResponse(body, 403, "https://aniworld.to")))
        assertFalse(HttpClient.looksLikeCloudflare(HttpResponse(body, 200, "https://aniworld.to", challenge.headers)))
    }

    @Test
    fun redirectGateDetection() {
        val body = "window.parent.postMessage({ type: 'frameBridge', v: 1, t: 'x' }, '*');".encodeToByteArray()
        val headers = mapOf("server" to "ddos-guard")
        assertTrue(HttpClient.looksLikeCloudflare(HttpResponse(body, 200, "https://aniworld.to/r?t=abc", headers)))
        assertFalse(HttpClient.looksLikeCloudflare(
            HttpResponse(body, 200, "https://aniworld.to/anime/naruto/staffel-1/episode-1", headers)))
    }

    @Test
    fun cloudflareThrowsTypedError() = runTest {
        val cf = object : HttpFetching {
            override suspend fun send(request: HttpRequest) =
                HttpResponse("cf-chl".encodeToByteArray(), 503, request.url, mapOf("server" to "cloudflare"))
            override suspend fun probeStatus(request: HttpRequest) = 503
        }
        val error = assertThrows<AniworldException.CloudflareChallenge> { client(cf).getText("https://aniworld.to/") }
        assertEquals("https://aniworld.to/", error.url)
    }

    @Test
    fun throttleSpacesRequestsPerHost() = runTest {
        val throttle = RequestThrottle(timeSource = testTimeSource)
        throttle.wait("aniworld.to")
        throttle.wait("voe.sx")
        assertEquals(0, currentTime)
        throttle.wait("aniworld.to")
        assertEquals(400, currentTime)
        throttle.wait("aniworld.to")
        assertEquals(800, currentTime)
    }
}
