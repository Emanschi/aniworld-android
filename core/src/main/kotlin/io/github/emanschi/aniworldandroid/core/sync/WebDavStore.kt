package io.github.emanschi.aniworldandroid.core.sync

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Gelesene Stände der anderen Geräte; [complete] ist false, wenn eine Datei gerade nicht lesbar war. */
data class SyncRead(val snapshots: List<SyncSnapshot>, val complete: Boolean)

/** Wo die Sync-Dateien liegen. Blockiert; nur im Hintergrund aufrufen. */
interface SyncStore {
    fun readRemote(ownDeviceId: String): SyncRead
    fun write(snapshot: SyncSnapshot)

    companion object {
        const val FOLDER_NAME = ".aniworld-sync"
        const val DEVICES = "devices"
    }
}

/** Zugang zu einem WebDAV-Speicher. [toString] verrät das Passwort nicht. */
data class WebDavAccount(val url: String, val user: String, val password: String, val folder: String) {
    val host: String get() = url.toHttpUrlOrNull()?.host ?: url

    override fun toString() = "WebDavAccount($host)"
}

/** Fehler mit einem Text für den User. */
class WebDavException(message: String, val status: Int? = null) : IOException(message)

/**
 * Sync-Dateien auf einem WebDAV-Speicher (z. B. Nextcloud), mit demselben Aufbau wie im gewählten Ordner:
 * `<Ordner>/.aniworld-sync/devices/<deviceID>.json`.
 */
class WebDavStore(private val account: WebDavAccount, client: OkHttpClient = OkHttpClient(), private val allowHttp: Boolean = false) : SyncStore {
    // Weiterleitungen nicht folgen: Aus PUT würde sonst GET, und das Passwort ginge womöglich woanders hin.
    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()
    private val authorization = Credentials.basic(account.user, account.password, Charsets.UTF_8)
    private val base: HttpUrl = parse(account.url)
    private val folder: HttpUrl = base.directory(account.folder.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." })
    private val devices: HttpUrl = folder.directory(
        (if (folder.name() == SyncStore.FOLDER_NAME) emptyList() else listOf(SyncStore.FOLDER_NAME)) + SyncStore.DEVICES,
    )

    /**
     * Prüft die Zugangsdaten und findet bei Nextcloud/ownCloud die richtige Adresse, auch wenn nur die der
     * Startseite eingegeben wurde. Gibt das Konto mit der gefundenen Adresse zurück.
     */
    fun connect(): WebDavAccount {
        val root = base.newBuilder().query(null).fragment(null).build()
        val candidates = buildList {
            add(root)
            if ("remote.php" !in root.pathSegments) {
                add(root.directory(listOf("remote.php", "dav", "files", account.user)))
                add(root.directory(listOf("remote.php", "webdav")))
            }
        }
        var failure: WebDavException? = null
        for (url in candidates) {
            try {
                list(url)
                return account.copy(url = url.toString())
            } catch (e: WebDavException) {
                // Aussagekräftigster Fehler: falsche Anmeldung vor „hier ist kein WebDAV“.
                if (failure == null || e.status == 401) failure = e
            }
        }
        throw failure!!
    }

    override fun readRemote(ownDeviceId: String): SyncRead {
        val names = try {
            list(devices)
        } catch (e: WebDavException) {
            // Noch nie abgeglichen: Der Ordner entsteht beim ersten Schreiben.
            if (e.status == 404 || e.status == 409) return SyncRead(emptyList(), complete = true)
            throw e
        }
        var complete = true
        val snapshots = names
            .filter { !it.startsWith(".") && it.endsWith(".json") && it != "$ownDeviceId.json" }
            .mapNotNull { name ->
                val text = try {
                    request("GET", devices.file(name)) { it.body.string() }
                } catch (e: IOException) {
                    if ((e as? WebDavException)?.status != 404) complete = false
                    return@mapNotNull null
                }
                val snapshot = SyncSnapshotJson.decode(text)
                if (snapshot == null) complete = false
                snapshot?.takeIf { it.schemaVersion <= SyncSnapshot.CURRENT_SCHEMA_VERSION && it.deviceId != ownDeviceId }
            }
        return SyncRead(snapshots, complete)
    }

    override fun write(snapshot: SyncSnapshot) {
        val body = SyncSnapshotJson.encode(snapshot).toRequestBody(JSON)
        val target = devices.file("${snapshot.deviceId}.json")
        try {
            request("PUT", target, body) { }
        } catch (e: WebDavException) {
            if (e.status != 404 && e.status != 409 && e.status != 403) throw e
            createFolders()
            request("PUT", target, body) { }
        }
    }

    private fun createFolders() {
        val from = base.pathSegments.count { it.isNotEmpty() }
        val all = devices.pathSegments.filter { it.isNotEmpty() }
        for (n in from + 1..all.size) {
            val url = devices.newBuilder().encodedPath("/").build().directory(all.take(n))
            try {
                request("MKCOL", url) { }
            } catch (e: WebDavException) {
                if (e.status != 405) throw e // 405 = gibt es schon
            }
        }
    }

    /** Namen der Dateien (nicht Ordner) direkt in [url]. */
    private fun list(url: HttpUrl): List<String> {
        val xml = request("PROPFIND", url, PROPFIND_BODY.toRequestBody(XML), mapOf("Depth" to "1")) { response ->
            if (response.code != 207) throw WebDavException(NO_WEBDAV, response.code)
            response.body.string()
        }
        // Präfixe wie „d:“ sind je nach Server verschieden.
        val responses = Jsoup.parse(xml, "", Parser.xmlParser()).allElements.filter { it.local() == "response" }
        return responses.filter { r -> r.allElements.none { it.local() == "collection" } }
            .mapNotNull { r -> r.allElements.firstOrNull { it.local() == "href" }?.text()?.trim() }
            .mapNotNull { url.resolve(it)?.name() }
    }

    private fun <T> request(
        method: String,
        url: HttpUrl,
        body: RequestBody? = null,
        headers: Map<String, String> = emptyMap(),
        read: (Response) -> T,
    ): T {
        val request = Request.Builder().url(url).method(method, body)
            .header("Authorization", authorization)
            .header("User-Agent", "AniWorld-Sync")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful) return read(response)
            throw WebDavException(
                when (response.code) {
                    in 300..399 -> "Die Adresse leitet weiter. Trage die endgültige WebDAV-Adresse ein."
                    401 -> "Benutzername oder App-Passwort stimmt nicht."
                    403 -> "Der Speicher erlaubt hier keinen Zugriff."
                    404, 405, 501 -> NO_WEBDAV
                    423 -> "Die Sync-Datei ist gerade gesperrt. Versuche es später noch einmal."
                    429 -> "Der Speicher meldet zu viele Anfragen. Versuche es später noch einmal."
                    507 -> "Der Online-Speicher ist voll."
                    else -> "Der Online-Speicher antwortet mit Fehler ${response.code}."
                },
                response.code,
            )
        }
    }

    private fun parse(address: String): HttpUrl {
        val trimmed = address.trim()
        val url = (if ("://" in trimmed) trimmed else "https://$trimmed").toHttpUrlOrNull()
            ?: throw WebDavException("Diese Adresse ist ungültig.")
        if (!url.isHttps && !allowHttp) throw WebDavException("Die Adresse muss mit https:// beginnen, sonst ginge dein Passwort unverschlüsselt durchs Netz.")
        return url.newBuilder().username("").password("").query(null).fragment(null).build().directory(emptyList())
    }

    private fun org.jsoup.nodes.Element.local() = tagName().substringAfter(':').lowercase()

    private fun HttpUrl.name(): String = pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()

    /** Adresse eines Unterordners, immer mit „/“ am Ende. */
    private fun HttpUrl.directory(names: List<String>): HttpUrl {
        val b = newBuilder()
        if (pathSegments.last().isNotEmpty()) b.addPathSegment("")
        for (n in names) {
            b.setPathSegment(b.build().pathSize - 1, n)
            b.addPathSegment("")
        }
        return b.build()
    }

    private fun HttpUrl.file(name: String): HttpUrl = newBuilder().setPathSegment(pathSize - 1, name).build()

    private companion object {
        const val NO_WEBDAV = "Unter dieser Adresse antwortet kein WebDAV-Speicher."
        val JSON = "application/json; charset=utf-8".toMediaType()
        val XML = "application/xml; charset=utf-8".toMediaType()
        const val PROPFIND_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"
    }
}
