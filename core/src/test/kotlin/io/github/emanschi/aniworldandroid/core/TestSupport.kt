package io.github.emanschi.aniworldandroid.core

import io.github.emanschi.aniworldandroid.core.http.HttpFetching
import io.github.emanschi.aniworldandroid.core.http.HttpRequest
import io.github.emanschi.aniworldandroid.core.http.HttpResponse
import java.io.IOException

/** Feste Antworten: exakte URL -> Antwort (sonst 404); merkt sich die Anfragen (wie `FakeHTTP` in iOS). */
class FakeHttp(private val routes: Map<String, Canned> = emptyMap()) : HttpFetching {
    data class Canned(val status: Int, val body: String = "", val finalUrl: String? = null)

    val requested = mutableListOf<String>()
    val probed = mutableListOf<String>()
    var failAll = false

    override suspend fun send(request: HttpRequest): HttpResponse {
        if (failAll) throw IOException("offline")
        synchronized(this) { requested += request.url }
        val canned = routes[request.url] ?: code(404)
        return HttpResponse(canned.body.encodeToByteArray(), canned.status, canned.finalUrl ?: request.url)
    }

    override suspend fun probeStatus(request: HttpRequest): Int {
        if (failAll) throw IOException("offline")
        synchronized(this) { probed += request.url }
        return (routes[request.url] ?: code(404)).status
    }

    companion object {
        fun ok(body: String = "") = Canned(200, body)
        fun code(code: Int) = Canned(code)
    }
}

/** Liest gespeicherte Seiten aus `src/test/resources/fixtures/` (Gegenstück zu `Fixture` im iOS-Repo). */
object Fixture {
    fun text(name: String): String =
        checkNotNull(Fixture::class.java.getResource("/fixtures/$name")) { "Fixture fehlt: $name" }.readText()
}
