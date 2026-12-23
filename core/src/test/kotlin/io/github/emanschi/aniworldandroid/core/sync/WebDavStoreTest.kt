package io.github.emanschi.aniworldandroid.core.sync

import io.github.emanschi.aniworldandroid.core.library.LibraryState
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Credentials
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Prüft gegen einen kleinen nachgebauten WebDAV-Server im Speicher. */
class WebDavStoreTest {
    private val server = MockWebServer()
    private val folders = mutableSetOf("/dav/")
    private val files = mutableMapOf<String, String>()
    private val broken = mutableSetOf<String>()

    @BeforeEach
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = handle(request)
        }
        server.start()
    }

    @AfterEach
    fun stop() = server.close()

    private fun code(c: Int, body: String = "") = MockResponse.Builder().code(c).body(body).build()

    private fun handle(r: RecordedRequest): MockResponse {
        val path = r.url.encodedPath
        if (r.headers["Authorization"] != Credentials.basic("ich", "geheim", Charsets.UTF_8)) return code(401)
        val parent = path.trimEnd('/').substringBeforeLast('/') + "/"
        return when (r.method) {
            "PROPFIND" -> if (path !in folders) code(404) else code(207, buildString {
                append("""<?xml version="1.0"?><D:multistatus xmlns:D="DAV:">""")
                append("<D:response><D:href>$path</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>")
                files.keys.filter { it.substringBeforeLast('/') + "/" == path }.forEach {
                    append("<D:response><D:href>$it</D:href><D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat></D:response>")
                }
                append("</D:multistatus>")
            })
            "MKCOL" -> when {
                path in folders -> code(405)
                parent !in folders -> code(409)
                else -> { folders += path; code(201) }
            }
            "PUT" -> if (parent !in folders) code(409) else { files[path] = r.body!!.utf8(); code(201) }
            "GET" -> if (path in broken) code(500) else files[path]?.let { code(200, it) } ?: code(404)
            else -> code(405)
        }
    }

    private fun account(path: String = "/dav", password: String = "geheim", folder: String = "Mein Ordner") =
        WebDavAccount(server.url(path).toString(), "ich", password, folder)
    private fun store(a: WebDavAccount = account()) = WebDavStore(a, allowHttp = true)
    private fun snapshot(id: String) =
        SyncSnapshot(deviceId = id, deviceName = "Gerät $id", writtenAt = Instant.ofEpochSecond(1_800_000_000), state = LibraryState())

    @Test
    fun createsFoldersAndExchangesSnapshots() {
        val store = store()
        assertEquals(SyncRead(emptyList(), true), store.readRemote("a"))
        store.write(snapshot("a"))
        store.write(snapshot("b"))
        store.write(snapshot("a"))
        assertTrue("/dav/Mein%20Ordner/.aniworld-sync/devices/a.json" in files)
        assertEquals(listOf("b"), store.readRemote("a").snapshots.map { it.deviceId })
        broken += "/dav/Mein%20Ordner/.aniworld-sync/devices/b.json"
        assertEquals(SyncRead(emptyList(), false), store.readRemote("a"))
    }

    @Test
    fun findsNextcloudAddress() {
        folders += "/remote.php/dav/files/ich/"
        val found = store(account("/")).connect()
        assertEquals(server.url("/remote.php/dav/files/ich/").toString(), found.url)
        assertEquals(server.url("/dav/").toString(), store().connect().url)
    }

    @Test
    fun wrongPasswordIsNamedAndNeverShown() {
        val e = assertThrows(WebDavException::class.java) { store(account(password = "falsch")).connect() }
        assertEquals(401, e.status)
        assertFalse(account().toString().contains("geheim"))
        assertThrows(WebDavException::class.java) { WebDavStore(account()) }
    }

    @Test
    fun redirectsAreNotFollowed() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                MockResponse.Builder().code(302).addHeader("Location", "/anderswo").build()
        }
        assertEquals(302, assertThrows(WebDavException::class.java) { store().write(snapshot("a")) }.status)
        assertEquals(1, server.requestCount)
    }
}
