package io.github.emanschi.aniworldandroid.update

import android.content.Context
import androidx.core.content.edit
import io.github.emanschi.aniworldandroid.core.update.Announcement
import io.github.emanschi.aniworldandroid.core.update.TextSpan
import io.github.emanschi.aniworldandroid.notify.Notifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Lädt Ankündigungen von GitHub (siehe [Announcement]) und merkt sich, welche gelesen sind. */
class AnnouncementCenter(context: Context, private val appVersion: String) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("announcements", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val loading = Mutex()

    private val _all = MutableStateFlow(
        prefs.getString(KEY_CACHE, null)?.let { runCatching { Announcement.parse(it) }.getOrNull() }.orEmpty(),
    )
    val all: StateFlow<List<Announcement>> = _all.asStateFlow()
    private val seen = MutableStateFlow(ids(KEY_SEEN))

    /** Was noch gezeigt werden soll. */
    val unread: StateFlow<List<Announcement>> = combine(_all, seen) { all, seen -> Announcement.unread(all, seen, Instant.now()) }
        .stateIn(scope, SharingStarted.Eagerly, Announcement.unread(_all.value, seen.value, Instant.now()))

    fun check() {
        scope.launch { refresh() }
    }

    /** @param force fragt auch kurz nach der letzten Anfrage, wenn der User die Liste öffnet. */
    suspend fun refresh(force: Boolean = false) {
        if (!force && abs(System.currentTimeMillis() - prefs.getLong(KEY_LAST_CHECK, 0)) < THROTTLE_MILLIS) return
        if (!loading.tryLock()) return
        try {
            withContext(Dispatchers.IO) { load() }?.let { _all.value = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ohne Verbindung oder über dem Limit von GitHub bleiben die gespeicherten.
        } finally {
            loading.unlock()
        }
    }

    private fun load(): List<Announcement>? {
        val request = Request.Builder().url(Announcement.SOURCE)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AniWorld-Android/$appVersion")
            .apply { prefs.getString(KEY_ETAG, null)?.let { header("If-None-Match", it) } }
            .build()
        return client.newCall(request).execute().use { response ->
            prefs.edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
            if (response.code != 200) return null
            val body = response.body.string()
            val loaded = Announcement.parse(body)
            prefs.edit { putString(KEY_CACHE, body).putString(KEY_ETAG, response.header("ETag")) }
            loaded
        }
    }

    fun markSeen(items: List<Announcement>) {
        if (items.all { it.id in seen.value }) return
        seen.value += items.map { it.id }
        store(KEY_SEEN, seen.value)
        items.forEach { Notifier.cancel(appContext, tag(it)) }
    }

    /** Aus der Prüfung im Hintergrund: eine Mitteilung pro Ankündigung; ein Tipp öffnet die App, die den Text zeigt. */
    suspend fun checkAndNotify() {
        refresh()
        if (!Notifier.canNotify(appContext)) return
        val notified = ids(KEY_NOTIFIED)
        val new = Announcement.unread(_all.value, seen.value + notified, Instant.now())
        for (item in new) {
            val text = TextSpan.parse(item.text).joinToString("") { it.text }
            Notifier.post(appContext, Notifier.CHANNEL_ANNOUNCEMENTS, tag(item), item.title, text.take(300))
        }
        if (new.isNotEmpty()) store(KEY_NOTIFIED, notified + new.map { it.id })
    }

    private fun tag(item: Announcement) = "announcement-${item.id}"
    private fun ids(key: String): Set<Int> = prefs.getStringSet(key, null).orEmpty().mapNotNull(String::toIntOrNull).toSet()
    private fun store(key: String, ids: Set<Int>) = prefs.edit { putStringSet(key, ids.map(Int::toString).toSet()) }

    private companion object {
        const val KEY_CACHE = "cache"
        const val KEY_SEEN = "seen"
        const val KEY_NOTIFIED = "notified"
        const val KEY_LAST_CHECK = "lastCheck"
        const val KEY_ETAG = "etag"

        /** GitHub erlaubt 60 Anfragen pro Stunde und Adresse, zusammen mit der Update-Prüfung. */
        const val THROTTLE_MILLIS = 15 * 60_000L
    }
}
