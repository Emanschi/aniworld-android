package io.github.emanschi.aniworldandroid.data

import android.content.Context
import android.webkit.CookieManager
import io.github.emanschi.aniworldandroid.core.http.MemoryCookieJar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONObject
import java.io.File

/**
 * Optionales Login bei aniworld.to (Gegenstück zu `AniworldAuthStore`). Das Cookie `remember_token`
 * wird nach dem Login in der WebView übernommen und lokal in `noBackupFilesDir` gespeichert (nicht in
 * Sicherungen). Es geht nur an aniworld.to, nie an Video-Hoster.
 */
class AuthStore(context: Context) : CookieJar {
    private val file = File(context.applicationContext.noBackupFilesDir, "aniworld-auth.json")
    private val session = MemoryCookieJar()
    @Volatile private var token: Cookie? = load()

    private val _signedIn = MutableStateFlow(token != null)
    val isSignedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        session.saveFromResponse(url, cookies)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val fromSession = session.loadForRequest(url)
        val stored = token?.takeIf { it.matches(url) && it.expiresAt > System.currentTimeMillis() } ?: return fromSession
        return fromSession.filterNot { it.name == stored.name } + stored
    }

    /**
     * Übernimmt die Cookies der Login-WebView. Gibt `true` zurück, sobald ein Login-Cookie gefunden
     * wurde.
     */
    fun captureFromWebView(): Boolean {
        val manager = CookieManager.getInstance()
        val url = HttpUrl.Builder().scheme("https").host(SITE_HOST).build()
        val raw = manager.getCookie(url.toString()) ?: return false
        val parsed = raw.split(';').mapNotNull { part ->
            val name = part.substringBefore('=').trim()
            val value = part.substringAfter('=', "").trim()
            if (name.isEmpty()) null else name to value
        }
        // Cloudflare- und Sitzungs-Cookies für diese Sitzung übernehmen.
        session.saveFromResponse(url, parsed.map { (n, v) -> cookie(n, v, System.currentTimeMillis() + SESSION_MILLIS) })
        val auth = parsed.firstOrNull { (n, v) -> isAuthCookie(n) && v.isNotEmpty() } ?: return false
        val stored = cookie(auth.first, auth.second, System.currentTimeMillis() + YEAR_MILLIS)
        token = stored
        save(stored)
        _signedIn.value = true
        return true
    }

    fun signOut() {
        token = null
        file.delete()
        _signedIn.value = false
        val manager = CookieManager.getInstance()
        val site = "https://$SITE_HOST"
        manager.getCookie(site)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
            manager.setCookie(site, "$name=; Max-Age=0; Path=/")
            manager.setCookie(site, "$name=; Max-Age=0; Path=/; Domain=.$SITE_HOST")
        }
        manager.flush()
        val url = HttpUrl.Builder().scheme("https").host(SITE_HOST).build()
        session.saveFromResponse(url, session.loadForRequest(url).map { cookie(it.name, "", 0) })
    }

    private fun cookie(name: String, value: String, expiresAt: Long) = Cookie.Builder()
        .name(name)
        .value(value)
        .domain(SITE_HOST)
        .path("/")
        .secure()
        .httpOnly()
        .expiresAt(expiresAt)
        .build()

    private fun load(): Cookie? = runCatching {
        if (!file.exists()) return null
        val json = JSONObject(file.readText())
        val expires = json.optLong("expiresAt", 0)
        if (expires <= System.currentTimeMillis()) {
            file.delete()
            return null
        }
        cookie(json.getString("name"), json.getString("value"), expires).takeIf { it.value.isNotEmpty() }
    }.getOrNull()

    private fun save(cookie: Cookie) {
        runCatching {
            val json = JSONObject().put("name", cookie.name).put("value", cookie.value).put("expiresAt", cookie.expiresAt)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.toString())
            tmp.renameTo(file)
        }
    }

    companion object {
        const val SITE_HOST = "aniworld.to"
        const val LOGIN_URL = "https://aniworld.to/login"
        private const val YEAR_MILLIS = 365L * 24 * 60 * 60 * 1000
        private const val SESSION_MILLIS = 12L * 60 * 60 * 1000

        fun isAuthCookie(name: String) = name == "remember_token" || name.startsWith("remember_")

        private val allowedSuffixes = listOf(
            "aniworld.to", "cloudflare.com", "cloudflareinsights.com", "hcaptcha.com", "altcha.org",
            "google.com", "gstatic.com", "googleapis.com", "jsdelivr.net",
        )

        /** Die Login-Seite darf nur aniworld.to und die Dienste der Sicherheitsprüfung laden. */
        fun isAllowedHost(host: String): Boolean {
            val h = host.lowercase()
            return allowedSuffixes.any { h == it || h.endsWith(".$it") }
        }
    }
}
