package io.github.emanschi.aniworldandroid.core.http

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class OkHttpTransportTest {
    private val server = MockWebServer()
    private val transport = OkHttpTransport()

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun sendsDefaultHeadersFollowsRedirectsAndKeepsCookies() = runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/ziel")
            .addHeader("Set-Cookie", "aniworld_session=abc; Path=/").build())
        server.enqueue(MockResponse.Builder().code(200).addHeader("X-Test", "1").body("hallo").build())

        val response = transport.get(server.url("/start").toString())
        assertEquals(200, response.status)
        assertEquals("hallo", response.text)
        assertEquals(server.url("/ziel").toString(), response.url)
        assertEquals("1", response.headers["x-test"])

        val first = server.takeRequest()
        assertEquals(HttpDefaults.USER_AGENT, first.headers["User-Agent"])
        assertEquals(HttpDefaults.ACCEPT_LANGUAGE, first.headers["Accept-Language"])
        assertEquals("aniworld_session=abc", server.takeRequest().headers["Cookie"])
    }

    @Test
    fun ownHeadersWin() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).build())
        transport.get(server.url("/").toString(), headers = mapOf("User-Agent" to "eigener", "Referer" to "https://voe.sx/"))
        val request = server.takeRequest()
        assertEquals("eigener", request.headers["User-Agent"])
        assertEquals("https://voe.sx/", request.headers["Referer"])
    }

    @Test
    fun probeStatusSendsRangeHeader() = runBlocking {
        server.enqueue(MockResponse.Builder().code(206).body("ab").build())
        assertEquals(206, transport.probeStatus(HttpRequest(server.url("/seg.ts").toString())))
        assertEquals("bytes=0-1", server.takeRequest().headers["Range"])
    }

    @Test
    fun postsBody() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("[]").build())
        transport.send(HttpRequest(server.url("/ajax/search").toString(), method = "POST",
            body = "keyword=naruto".encodeToByteArray(), contentType = "application/x-www-form-urlencoded"))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("keyword=naruto", request.body?.utf8())
    }
}
