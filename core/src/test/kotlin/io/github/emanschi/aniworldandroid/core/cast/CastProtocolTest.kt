package io.github.emanschi.aniworldandroid.core.cast

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CastProtocolTest {
    @Test
    fun framedMessageRoundTrips() {
        val message = CastMessage("sender-0", "receiver-0", CastProtocol.RECEIVER_NS, """{"type":"PING","ü":"ß"}""")
        val framed = message.framed()
        val length = CastMessage.frameLength(framed)
        assertEquals(framed.size - 4, length)
        assertEquals(message, CastMessage.decode(framed.copyOfRange(4, framed.size)))
    }

    @Test
    fun encodesKnownBytes() {
        // Feld 1 = 0, Feld 2 = "a", Feld 3 = "b", Feld 4 = "c", Feld 5 = 0, Feld 6 = "d"
        val expected = byteArrayOf(
            0, 0, 0, 16,
            0x08, 0x00, 0x12, 0x01, 'a'.code.toByte(), 0x1A, 0x01, 'b'.code.toByte(),
            0x22, 0x01, 'c'.code.toByte(), 0x28, 0x00, 0x32, 0x01, 'd'.code.toByte(),
        )
        assertEquals(expected.toList(), CastMessage("a", "b", "c", "d").framed().toList())
    }

    @Test
    fun longPayloadUsesMultiByteLength() {
        val payload = "x".repeat(300)
        val framed = CastMessage("s", "d", "n", payload).framed()
        assertEquals(payload, CastMessage.decode(framed.copyOfRange(4, framed.size))?.payload)
    }

    @Test
    fun decodeSkipsBinaryAndRejectsGarbage() {
        // Feld 7 (binär) wird übersprungen, Feld 6 gelesen.
        val bytes = byteArrayOf(0x3A, 0x02, 1, 2, 0x32, 0x01, 'z'.code.toByte())
        assertEquals("z", CastMessage.decode(bytes)?.payload)
        assertNull(CastMessage.decode(byteArrayOf(0x32, 0x05, 'a'.code.toByte())))
        assertNull(CastMessage.decode(byteArrayOf(0x0F)))
    }

    @Test
    fun appIdFallsBackToDefaultReceiver() {
        assertEquals(CastProtocol.DEFAULT_MEDIA_RECEIVER_APP_ID, CastProtocol.appId("  "))
        assertEquals("ABCD1234", CastProtocol.appId(" abcd1234 "))
    }

    @Test
    fun parsesReceiverStatus() {
        val payload = CastProtocol.parse(
            """{"type":"RECEIVER_STATUS","status":{"volume":{"level":0.4,"muted":true},"applications":[
               {"appId":"OTHER","transportId":"t0","sessionId":"s0"},
               {"appId":"abcd1234","transportId":"web-5","sessionId":"sess","namespaces":[
                 {"name":"urn:x-cast:com.google.cast.media"},{"name":"urn:x-cast:com.aniworldios.control"}]}]}}""",
        )!!
        assertEquals("RECEIVER_STATUS", CastProtocol.type(payload))
        val status = CastProtocol.receiverStatus(payload, "ABCD1234")
        assertEquals("web-5", status.app?.transportId)
        assertEquals("sess", status.app?.sessionId)
        assertTrue(status.app!!.hasControlChannel)
        assertEquals(0.4, status.volume)
        assertTrue(status.muted)
        assertNull(CastProtocol.receiverStatus(payload, CastProtocol.DEFAULT_MEDIA_RECEIVER_APP_ID).app)
    }

    @Test
    fun parsesMediaStatus() {
        val payload = CastProtocol.parse(
            """{"type":"MEDIA_STATUS","status":[{"mediaSessionId":3,"playerState":"PLAYING","currentTime":12.5,
               "media":{"duration":1440.0}}]}""",
        )!!
        val status = CastProtocol.mediaStatus(payload)!!
        assertEquals(3, status.mediaSessionId)
        assertEquals("PLAYING", status.playerState)
        assertEquals(12.5, status.currentTime)
        assertEquals(1440.0, status.duration)
        assertFalse(status.isOver)
        val finished = CastProtocol.mediaStatus(
            CastProtocol.parse("""{"type":"MEDIA_STATUS","status":[{"playerState":"IDLE","idleReason":"FINISHED"}]}""")!!,
        )!!
        assertTrue(finished.isOver)
        assertNull(CastProtocol.mediaStatus(CastProtocol.parse("""{"type":"MEDIA_STATUS","status":[]}""")!!))
    }

    @Test
    fun buildsLoadRequest() {
        val text = CastProtocol.load(
            CastProtocol.LoadRequest("http://10.0.0.2:8080/t/r/x", "application/x-mpegURL", "Naruto", "S01E01", "http://img", -5.0),
            requestId = 7,
        )
        val json = CastProtocol.parse(text)
        assertNotNull(json)
        assertEquals("LOAD", CastProtocol.type(json!!))
        assertTrue(text.contains("\"contentId\":\"http://10.0.0.2:8080/t/r/x\""))
        assertTrue(text.contains("\"subtitle\":\"S01E01\""))
        assertTrue(text.contains("\"images\":[{\"url\":\"http://img\"}]"))
        assertTrue(text.contains("\"currentTime\":0.0"))
        assertTrue(text.contains("\"requestId\":7"))
    }

    @Test
    fun buildsMediaCommands() {
        assertEquals(
            """{"type":"SEEK","mediaSessionId":2,"requestId":9,"currentTime":30.0}""",
            CastProtocol.mediaCommand("SEEK", 2, 9, 30.0),
        )
        assertEquals("""{"type":"PAUSE","mediaSessionId":2,"requestId":10}""", CastProtocol.mediaCommand("PAUSE", 2, 10))
        assertEquals("""{"type":"LAUNCH","appId":"CC1AD845","requestId":1}""", CastProtocol.launch("CC1AD845", 1))
    }
}

class CastIncomingTest {
    private fun msg(ns: String, payload: String, from: String = CastProtocol.RECEIVER_ID) =
        CastMessage(from, CastProtocol.SENDER_ID, ns, payload)

    @Test
    fun classifiesIncomingMessages() {
        val app = "CC1AD845"
        assertEquals(
            CastProtocol.Incoming.Ping("receiver-0"),
            CastProtocol.incoming(msg(CastProtocol.HEARTBEAT_NS, """{"type":"PING"}"""), app),
        )
        assertEquals(CastProtocol.Incoming.Closed, CastProtocol.incoming(msg(CastProtocol.CONNECTION_NS, """{"type":"CLOSE"}"""), app))
        // CLOSE einer App-Verbindung beendet nicht die ganze Verbindung.
        assertNull(CastProtocol.incoming(msg(CastProtocol.CONNECTION_NS, """{"type":"CLOSE"}""", from = "web-5"), app))
        assertEquals(CastProtocol.Incoming.LaunchError, CastProtocol.incoming(msg(CastProtocol.RECEIVER_NS, """{"type":"LAUNCH_ERROR"}"""), app))
        assertEquals(CastProtocol.Incoming.MediaError, CastProtocol.incoming(msg(CastProtocol.MEDIA_NS, """{"type":"LOAD_FAILED"}"""), app))
        assertTrue(CastProtocol.incoming(msg(CastProtocol.MEDIA_NS, """{"type":"MEDIA_STATUS","status":[{"playerState":"PAUSED"}]}"""), app) is CastProtocol.Incoming.Media)
        assertNull(CastProtocol.incoming(msg(CastProtocol.MEDIA_NS, "kein json"), app))
    }
}
