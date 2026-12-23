package io.github.emanschi.aniworldandroid.core.cast

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Konstanten, ausgehende Nachrichten und das Auswerten der Antworten des CASTV2-Protokolls
 * (Gegenstück zum Protokollteil von `CastClient.swift`). Ohne Netzwerk, damit es testbar bleibt.
 */
object CastProtocol {
    const val SENDER_ID = "sender-0"
    const val RECEIVER_ID = "receiver-0"
    const val DEFAULT_MEDIA_RECEIVER_APP_ID = "CC1AD845"

    /** Eigener Namespace des Web-Receivers (Überspringen, nächste Folge, Hinweise). Wie in iOS. */
    const val CONTROL_NS = "urn:x-cast:com.aniworldios.control"
    const val CONNECTION_NS = "urn:x-cast:com.google.cast.tp.connection"
    const val HEARTBEAT_NS = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val RECEIVER_NS = "urn:x-cast:com.google.cast.receiver"
    const val MEDIA_NS = "urn:x-cast:com.google.cast.media"

    const val PORT = 8009
    const val PING_INTERVAL_SECONDS = 5
    const val HEARTBEAT_TIMEOUT_MILLIS = 20_000L

    /** Hinweis, wenn der eigene Empfänger fehlt und Googles Standard-Player übernimmt. */
    const val FALLBACK_NOTICE = "Eigener Empfänger nicht verfügbar – der Standard-Player von Google wird verwendet."

    private val json = Json { ignoreUnknownKeys = true }

    /** App-ID aus den Einstellungen; leer heißt Googles Standard-Player. */
    fun appId(setting: String): String =
        setting.trim().uppercase().ifEmpty { DEFAULT_MEDIA_RECEIVER_APP_ID }

    fun parse(payload: String): JsonObject? =
        runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull()

    fun type(payload: JsonObject): String = payload.string("type").orEmpty()

    // ---- Ausgehend ----

    fun connect() = buildJsonObject { put("type", "CONNECT") }.toString()
    fun close() = buildJsonObject { put("type", "CLOSE") }.toString()
    fun ping() = buildJsonObject { put("type", "PING") }.toString()
    fun pong() = buildJsonObject { put("type", "PONG") }.toString()

    fun launch(appId: String, requestId: Int) = buildJsonObject {
        put("type", "LAUNCH"); put("appId", appId); put("requestId", requestId)
    }.toString()

    fun stopApp(sessionId: String, requestId: Int) = buildJsonObject {
        put("type", "STOP"); put("sessionId", sessionId); put("requestId", requestId)
    }.toString()

    fun getStatus(requestId: Int) = buildJsonObject {
        put("type", "GET_STATUS"); put("requestId", requestId)
    }.toString()

    fun setVolume(level: Double?, muted: Boolean?, requestId: Int) = buildJsonObject {
        put("type", "SET_VOLUME")
        put("volume", buildJsonObject {
            level?.let { put("level", it.coerceIn(0.0, 1.0)) }
            muted?.let { put("muted", it) }
        })
        put("requestId", requestId)
    }.toString()

    data class LoadRequest(
        val url: String,
        val contentType: String,
        val title: String,
        val subtitle: String? = null,
        val imageUrl: String? = null,
        val startTime: Double = 0.0,
        val autoplay: Boolean = true,
    )

    fun load(request: LoadRequest, requestId: Int) = buildJsonObject {
        put("type", "LOAD")
        put("requestId", requestId)
        put("media", buildJsonObject {
            put("contentId", request.url)
            put("contentType", request.contentType)
            put("streamType", "BUFFERED")
            put("metadata", buildJsonObject {
                put("metadataType", 0)
                put("title", request.title)
                request.subtitle?.takeIf { it.isNotEmpty() }?.let { put("subtitle", it) }
                request.imageUrl?.let { url -> put("images", buildJsonArray { add(buildJsonObject { put("url", url) }) }) }
            })
        })
        put("autoplay", request.autoplay)
        put("currentTime", request.startTime.coerceAtLeast(0.0))
    }.toString()

    /** PLAY, PAUSE, STOP oder SEEK (mit `currentTime`) für die laufende Mediensitzung. */
    fun mediaCommand(type: String, mediaSessionId: Int, requestId: Int, currentTime: Double? = null) = buildJsonObject {
        put("type", type)
        put("mediaSessionId", mediaSessionId)
        put("requestId", requestId)
        currentTime?.let { put("currentTime", it.coerceAtLeast(0.0)) }
    }.toString()

    // ---- Eingehend ----

    /** Die laufende Empfänger-App aus RECEIVER_STATUS, falls es die gestartete ist. */
    data class RunningApp(val transportId: String, val sessionId: String, val namespaces: List<String>) {
        val hasControlChannel get() = CONTROL_NS in namespaces
    }

    data class ReceiverStatus(val app: RunningApp?, val volume: Double?, val muted: Boolean)

    fun receiverStatus(payload: JsonObject, appId: String): ReceiverStatus {
        val status = payload["status"] as? JsonObject
        val volume = status?.get("volume") as? JsonObject
        val apps = (status?.get("applications") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val app = apps.firstOrNull { it.string("appId")?.uppercase() == appId }?.let { entry ->
            val transport = entry.string("transportId") ?: return@let null
            val session = entry.string("sessionId") ?: return@let null
            val namespaces = (entry["namespaces"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.string("name") }
            RunningApp(transport, session, namespaces)
        }
        return ReceiverStatus(
            app = app,
            volume = (volume?.get("level") as? JsonPrimitive)?.doubleOrNull?.coerceIn(0.0, 1.0),
            muted = (volume?.get("muted") as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    /** Ein Eintrag aus MEDIA_STATUS. [playerState]: IDLE, PLAYING, PAUSED oder BUFFERING. */
    data class MediaStatus(
        val mediaSessionId: Int?,
        val playerState: String,
        val currentTime: Double,
        val duration: Double?,
        /** FINISHED, ERROR, CANCELLED oder INTERRUPTED (nur bei IDLE). */
        val idleReason: String?,
    ) {
        /** Die Mediensitzung ist vorbei; bis zum nächsten LOAD nicht mehr abfragen. */
        val isOver get() = playerState == "IDLE" && idleReason != null
    }

    fun mediaStatus(payload: JsonObject): MediaStatus? {
        val entry = (payload["status"] as? JsonArray)?.firstOrNull()?.let { it as? JsonObject } ?: return null
        val media = entry["media"] as? JsonObject
        return MediaStatus(
            mediaSessionId = (entry["mediaSessionId"] as? JsonPrimitive)?.intOrNull,
            playerState = entry.string("playerState") ?: "IDLE",
            currentTime = (entry["currentTime"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            duration = (media?.get("duration") as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 },
            idleReason = entry.string("idleReason"),
        )
    }

    /** Antworten, mit denen der Empfänger ein LOAD oder einen Befehl ablehnt. */
    val MEDIA_ERRORS = setOf("LOAD_FAILED", "INVALID_REQUEST", "INVALID_PLAYER_STATE")

    /** Eingehende Nachricht, fertig ausgewertet (die App braucht so kein JSON). */
    sealed interface Incoming {
        /** Lebenszeichen des Geräts; mit PONG an [from] beantworten. */
        data class Ping(val from: String) : Incoming
        /** Das Gerät (nicht nur eine App) beendet die Verbindung. */
        data object Closed : Incoming
        data class Receiver(val status: ReceiverStatus) : Incoming
        data object LaunchError : Incoming
        data class Media(val status: MediaStatus) : Incoming
        /** LOAD oder ein Befehl wurde abgelehnt. */
        data object MediaError : Incoming
        /** Der Empfänger läuft, spielt aber nichts. */
        data object NoMedia : Incoming
    }

    /** Wertet eine Nachricht aus; `null` bei unbekannten oder unwichtigen Nachrichten. */
    fun incoming(message: CastMessage, appId: String): Incoming? {
        val json = parse(message.payload) ?: return null
        val type = type(json)
        return when (message.namespace) {
            HEARTBEAT_NS -> if (type == "PING") Incoming.Ping(message.sourceId) else null
            CONNECTION_NS -> if (type == "CLOSE" && message.sourceId == RECEIVER_ID) Incoming.Closed else null
            RECEIVER_NS -> when (type) {
                "RECEIVER_STATUS" -> Incoming.Receiver(receiverStatus(json, appId))
                "LAUNCH_ERROR" -> Incoming.LaunchError
                else -> null
            }
            MEDIA_NS -> when (type) {
                "MEDIA_STATUS" -> mediaStatus(json)?.let { Incoming.Media(it) }
                    ?: Incoming.NoMedia.takeIf { (json["status"] as? JsonArray)?.isEmpty() == true }
                in MEDIA_ERRORS -> Incoming.MediaError
                else -> null
            }
            else -> null
        }
    }

    /** Nachricht an den eigenen Web-Receiver (Namespace [CONTROL_NS]). */
    fun control(type: String, fields: Map<String, Any?> = emptyMap()) = buildJsonObject {
        put("type", type)
        for ((key, value) in fields) when (value) {
            null -> Unit
            is String -> put(key, value)
            is Number -> put(key, value)
            is Boolean -> put(key, value)
            else -> put(key, value.toString())
        }
    }.toString()

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
