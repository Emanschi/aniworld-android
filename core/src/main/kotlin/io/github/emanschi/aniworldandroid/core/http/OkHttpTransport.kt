package io.github.emanschi.aniworldandroid.core.http

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Feste Werte für Anfragen an aniworld.to und die Hoster. */
object HttpDefaults {
    /** Browser-Kennung eines aktuellen Android-Chrome; manche Hoster liefern sonst andere Seiten. */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 16; Pixel 10) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/143.0.0.0 Mobile Safari/537.36"
    const val ACCEPT_LANGUAGE = "de-DE,de;q=0.9,en;q=0.6"
}

/**
 * Cookies nur im Speicher (Sitzung der Seite). Die App kann einen eigenen [CookieJar] übergeben,
 * z. B. um das optionale Login-Cookie `remember_token` dauerhaft zu speichern.
 */
class MemoryCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (cookie in cookies) {
            this.cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            this.cookies += cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }
}

/** Transport über OkHttp. Setzt User-Agent und Sprache, falls die Anfrage keine eigenen mitbringt. */
class OkHttpTransport(
    cookieJar: CookieJar = MemoryCookieJar(),
    baseClient: OkHttpClient = OkHttpClient(),
) : HttpFetching {

    private val client: OkHttpClient = baseClient.newBuilder()
        .cookieJar(cookieJar)
        .connectTimeout(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .readTimeout(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .writeTimeout(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .callTimeout(RESOURCE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .build()

    override suspend fun send(request: HttpRequest): HttpResponse =
        execute(request, extraHeaders = emptyMap()) { response ->
            HttpResponse(
                body = response.body.bytes(),
                status = response.code,
                url = response.request.url.toString(),
                headers = response.headers.toMultimap().mapKeys { it.key.lowercase() }
                    .mapValues { it.value.joinToString(", ") },
            )
        }

    /** Fragt nur die ersten zwei Bytes an und liest den Inhalt nicht, damit keine Segmente geladen werden. */
    override suspend fun probeStatus(request: HttpRequest): Int =
        execute(request, extraHeaders = mapOf("Range" to "bytes=0-1")) { it.code }

    private suspend fun <T> execute(
        request: HttpRequest,
        extraHeaders: Map<String, String>,
        read: (Response) -> T,
    ): T {
        val call = clientFor(request).newCall(prepared(request, extraHeaders))
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(read) }
                    if (!cont.isActive) return
                    result.fold(cont::resume, cont::resumeWithException)
                }
            })
        }
    }

    /** Nie länger als der Standard; Aufrufer dürfen eine kürzere Zeitgrenze verlangen. */
    private fun clientFor(request: HttpRequest): OkHttpClient {
        val timeout = request.timeoutMillis?.takeIf { it < TIMEOUT_MILLIS } ?: return client
        return client.newBuilder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun prepared(request: HttpRequest, extraHeaders: Map<String, String>): Request {
        val builder = Request.Builder().url(request.url)
        val headers = request.headers + extraHeaders
        headers.forEach { (name, value) -> builder.header(name, value) }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", HttpDefaults.USER_AGENT)
        }
        if (headers.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            builder.header("Accept-Language", HttpDefaults.ACCEPT_LANGUAGE)
        }
        val body = request.body?.toRequestBody(request.contentType?.toMediaTypeOrNull())
        builder.method(request.method, body)
        return builder.build()
    }

    companion object {
        const val TIMEOUT_MILLIS = 20_000L
        const val RESOURCE_TIMEOUT_MILLIS = 60_000L
    }
}
