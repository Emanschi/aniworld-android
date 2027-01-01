package io.github.emanschi.aniworldandroid.core.diagnostics

import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.json.ModelJson.bool
import io.github.emanschi.aniworldandroid.core.json.ModelJson.date
import io.github.emanschi.aniworldandroid.core.json.ModelJson.int
import io.github.emanschi.aniworldandroid.core.json.ModelJson.putDate
import io.github.emanschi.aniworldandroid.core.json.ModelJson.str
import io.github.emanschi.aniworldandroid.core.json.SafeFile
import io.github.emanschi.aniworldandroid.core.sync.WebDavException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors

/**
 * Schritte für den Fehlerbericht. Absichtlich eine feste Liste statt freiem Text: So können keine Titel,
 * Suchbegriffe oder Kontodaten hineingeraten.
 */
enum class LogStep(val text: String) {
    AppStarted("App gestartet"),
    HomeLoaded("Startseite geladen"),
    HomeFailed("Startseite fehlgeschlagen"),
    SeriesFailed("Serienseite fehlgeschlagen"),
    SearchFailed("Suche fehlgeschlagen"),
    StreamStarted("Stream startet"),
    StreamFailed("Stream nicht gefunden"),
    PlaybackFailed("Wiedergabe fehlgeschlagen"),
    OfflineStarted("Download wird abgespielt"),
    OfflineFailed("Download nicht abspielbar"),
    DownloadStarted("Download startet"),
    DownloadDone("Download fertig"),
    DownloadFailed("Download fehlgeschlagen"),
    CastConnected("Chromecast verbunden"),
    CastReconnecting("Chromecast verbindet neu"),
    CastFailed("Chromecast fehlgeschlagen"),
    SyncFailed("Synchronisierung fehlgeschlagen"),
    FileDamaged("Gespeicherte Datei war beschädigt"),
    SleepTimerSet("Schlaf-Timer gestellt"),
    UpdateLoaded("Update geladen"),
    UpdateAsked("Android fragt nach der Installation"),
    UpdateSilent("Android antwortet nicht auf das Update"),
    UpdateOtherWay("Update anders installiert"),
    UpdateFailed("Update fehlgeschlagen"),
}

data class LoggedEvent(val date: Instant, val text: String, val detail: String?, val isError: Boolean, val count: Int = 1)

/**
 * Die letzten Schritte und Fehler, nur auf diesem Gerät, für einen Bericht, den der User selbst schickt
 * (Gegenstück zu `EventLog` unter iOS). Die App sendet ihn nie von sich aus.
 */
class EventLog(private val file: File?, private val clock: () -> Instant = Instant::now) {
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "eventlog").apply { isDaemon = true } }
    private var stored: List<LoggedEvent> = runCatching { file?.takeIf { it.isFile }?.readText()?.let(::decode) }.getOrNull().orEmpty()

    val events: List<LoggedEvent> @Synchronized get() = stored

    fun add(step: LogStep, hoster: String? = null) = append(step, hoster?.let(::hosterName), isError = false)

    fun addError(step: LogStep, error: Throwable?, hoster: String? = null) {
        if (error is CancellationException || error is AniworldException.Cancelled) return
        append(step, listOfNotNull(hoster?.let(::hosterName), error?.let(::summary)).joinToString(" · ").ifEmpty { null }, isError = true)
    }

    @Synchronized
    fun clear() {
        stored = emptyList()
        save()
    }

    /** Wartet, bis alles geschrieben ist. */
    fun flush() {
        writer.submit { }.get()
    }

    @Synchronized
    private fun append(step: LogStep, detail: String?, isError: Boolean) {
        val now = clock()
        val last = stored.lastOrNull()
        val next = if (last != null && last.text == step.text && last.detail == detail && last.isError == isError) {
            stored.dropLast(1) + last.copy(date = now, count = last.count + 1)
        } else {
            stored + LoggedEvent(now, step.text, detail, isError)
        }
        stored = next.filter { Duration.between(it.date, now) <= MAX_AGE }.takeLast(CAPACITY)
        save()
    }

    private fun save() {
        val target = file ?: return
        val snapshot = stored
        writer.execute { runCatching { SafeFile.write(target, encode(snapshot)) } }
    }

    companion object {
        const val CAPACITY = 100
        val MAX_AGE: Duration = Duration.ofDays(7)

        private fun encode(events: List<LoggedEvent>) = JsonArray(events.map { e ->
            buildJsonObject {
                putDate("date", e.date)
                put("text", e.text)
                e.detail?.let { put("detail", it) }
                put("isError", e.isError)
                put("count", e.count)
            }
        }).toString()

        private fun decode(text: String): List<LoggedEvent> =
            (Json.parseToJsonElement(text) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { o ->
                LoggedEvent(o.date("date") ?: return@mapNotNull null, o.str("text") ?: return@mapNotNull null, o.str("detail"), o.bool("isError") ?: false, o.int("count") ?: 1)
            }

        /** Art des Fehlers, Status und Art der Seite; nie eine Serie, ein Suchbegriff oder ein Systemtext. */
        fun summary(error: Throwable): String = when (error) {
            is AniworldException.Http -> "HTTP ${error.status} · ${address(error.url)}"
            is AniworldException.CloudflareChallenge -> "Sicherheitsprüfung · ${address(error.url)}"
            is AniworldException.Parsing -> "Seite nicht lesbar"
            is AniworldException.NoPlayableStream -> "Kein abspielbarer Stream"
            is AniworldException.Cancelled -> "Abgebrochen"
            is WebDavException -> "WebDAV" + (error.status?.let { " $it" } ?: "")
            is IOException -> "Netzwerkfehler ${error.javaClass.simpleName}"
            else -> clean(error.javaClass.simpleName)
        }

        /** Teile einer Adresse, die nur die Art der Seite verraten; alles andere könnte eine Serie nennen. */
        private val knownPathParts = setOf(
            "anime", "animes", "stream", "api", "search", "suggest", "calendar", "genre", "suche", "login", "redirect", "account",
        )

        fun address(url: String): String {
            val u = url.toHttpUrlOrNull() ?: return "<Adresse>"
            return clean(u.host) + "/" + u.pathSegments.filter { it.isNotEmpty() }.joinToString("/") { if (it in knownPathParts) it else "…" }
        }

        fun hosterName(name: String): String = name.filter { it.isLetterOrDigit() }.take(20)

        private val cleaners = listOf(
            Regex("""[A-Za-z][A-Za-z0-9+.-]*://\S+""") to "<Adresse>",
            Regex("""\S+@\S+""") to "<Mail>",
            Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""") to "<IP>",
            Regex("""[0-9A-Fa-f]{0,4}(:[0-9A-Fa-f]{0,4}){2,7}""") to "<IP>",
            Regex("""[A-Za-z0-9_-]{32,}""") to "<…>",
            Regex("""[`\s]+""") to " ",
        )

        /** Text von außen: keine Adressen, Mails, IPs oder Tokens. */
        fun clean(text: String): String = cleaners.fold(text) { t, (pattern, replacement) -> pattern.replace(t, replacement) }.take(120)
    }
}

/** Der Text hinter „Fehler melden“. Was der Bildschirm zeigt, steht genau so im Link. */
data class ErrorReport(val text: String, val issueUrl: String) {
    companion object {
        private const val NEW_ISSUE = "https://github.com/Emanschi/aniworld-android/issues/new"

        /** Ab etwa 8000 Zeichen antwortet GitHub mit einem Fehler. */
        const val MAX_URL_LENGTH = 7000

        fun create(events: List<LoggedEvent>, environment: List<String>, now: Instant = Instant.now()): ErrorReport {
            val lines = events.map { line(it, now) }
            val title = "Fehler: " + events.lastOrNull { it.isError }?.text.orEmpty()
            var skipped = 0
            while (true) {
                // Die neuesten Schritte sind am wichtigsten, also fallen die ältesten zuerst weg.
                val text = (environment + "" + lines.drop(skipped).ifEmpty { listOf("Noch keine Ereignisse") }).joinToString("\n")
                val url = url(title, text)
                if (url.length <= MAX_URL_LENGTH || skipped >= lines.size) return ErrorReport(text, url)
                skipped++
            }
        }

        private fun line(e: LoggedEvent, now: Instant): String = buildString {
            append(age(Duration.between(e.date, now).seconds)).append(if (e.isError) " ✗ " else " · ").append(e.text)
            e.detail?.let { append(" ($it)") }
            if (e.count > 1) append(" ×${e.count}")
        }

        /** Nur, wie lange es her ist; die Uhrzeit geht niemanden etwas an. */
        fun age(seconds: Long): String {
            val s = maxOf(0, seconds)
            return when {
                s < 60 -> "vor $s s"
                s < 3600 -> "vor ${s / 60} min"
                s < 86_400 -> "vor ${s / 3600} h"
                else -> "vor ${s / 86_400} T"
            }
        }

        private fun url(title: String, text: String): String {
            val body = "**Was ist passiert?**\n\n\n**Was hast du davor gemacht?**\n\n\n**Bericht der App**\n```\n$text\n```\n"
            fun enc(t: String) = URLEncoder.encode(t, "UTF-8").replace("+", "%20")
            return "$NEW_ISSUE?title=${enc(title)}&body=${enc(body)}"
        }
    }
}
