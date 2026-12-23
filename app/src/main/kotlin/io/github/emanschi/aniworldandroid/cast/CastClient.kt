package io.github.emanschi.aniworldandroid.cast

import io.github.emanschi.aniworldandroid.core.cast.CastMessage
import io.github.emanschi.aniworldandroid.core.cast.CastProtocol
import io.github.emanschi.aniworldandroid.core.cast.CastProtocol.Incoming
import io.github.emanschi.aniworldandroid.core.cast.CastProtocol.MediaStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Schlanker Google-Cast-Sender (CASTV2) ohne Google-SDK (Gegenstück zu `CastClient.swift`).
 * Startet die eingestellte eigene Empfänger-App und fällt auf Googles Standard-Player zurück, wenn
 * es sie nicht gibt. Zustand und Rückrufe laufen auf dem Main-Thread.
 *
 * @param appIdSetting eigene Empfänger-App-ID aus den Einstellungen; leer = Standard-Player.
 */
class CastClient(val device: CastDiscovery.Device, appIdSetting: String) {
    sealed interface State {
        data object Idle : State
        data object Connecting : State
        data object Connected : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    var onMediaStatus: ((MediaStatus) -> Unit)? = null
    /** Kurzer Hinweis für den Nutzer (z. B. Wechsel auf den Standard-Player). */
    var onNotice: ((String) -> Unit)? = null
    /** Lautstärke des Fernsehers (0…1) und Stummschaltung aus RECEIVER_STATUS. */
    var onVolume: ((Double, Boolean) -> Unit)? = null
    /** Die laufende Empfänger-App hat den eigenen Steuer-Namespace (an)gemeldet. */
    var onControlChannel: ((Boolean) -> Unit)? = null

    /** Die Verbindung ist abgerissen, während etwas lief; der Client versucht, zurückzukommen. */
    var onConnectionLost: (() -> Unit)? = null
    /** Nach einem Abriss wieder bei der laufenden Sitzung. */
    var onReconnected: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "cast-writer").apply { isDaemon = true } }

    @Volatile private var socket: SSLSocket? = null
    @Volatile private var output: OutputStream? = null
    private var connectionJob: Job? = null
    private var tickJob: Job? = null
    private var lastReceived = 0L
    private var requestCounter = 0

    private var launchedAppId = CastProtocol.appId(appIdSetting)
    private var transportId: String? = null
    private var sessionId: String? = null
    private var mediaSessionId: Int? = null
    private var lastDuration: Double? = null
    private var pendingLoad: CastProtocol.LoadRequest? = null

    /** 0 = normale Verbindung, sonst Nummer des Versuchs, eine verlorene Sitzung wiederzubekommen. */
    private var reconnectAttempt = 0
    /** Befehle, bevor der Empfänger eine Mediensitzung gemeldet hat (Play/Pause und der letzte Sprung). */
    private var pendingPlayState: String? = null
    private var pendingSeek: Double? = null
    private var lastMediaSessionId: Int? = null
    /** Sitzung der vorigen Folge: Ihre verspäteten Meldungen werden ignoriert. */
    private var staleMediaSessionId: Int? = null
    /** Nach dem Wiederverbinden, bis der Empfänger sagt, was er spielt. */
    private var awaitsRejoinStatus = false

    /** Unser eigener Web-Receiver (mit Steuer-Namespace) läuft. */
    var hasControlChannel = false
        private set

    // ---- Öffentliche Schnittstelle ----

    fun connect() {
        if (_state.value == State.Connecting || _state.value == State.Connected) return
        reconnectAttempt = 0
        resetSession()
        _state.value = State.Connecting
        openConnection()
    }

    private fun openConnection() {
        val attempt = reconnectAttempt
        connectionJob = scope.launch {
            val timeout = if (attempt > 0) RECONNECT_TIMEOUT_MILLIS else CONNECT_TIMEOUT_MILLIS
            val opened = withContext(Dispatchers.IO) {
                runCatching {
                    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(TrustAll), SecureRandom()) }
                    // Cast-Geräte haben selbst signierte Zertifikate; deshalb wird jedes akzeptiert.
                    (context.socketFactory.createSocket() as SSLSocket).apply {
                        connect(InetSocketAddress(device.host, device.port), timeout)
                        // Ein hängender Verbindungsaufbau soll nicht ewig warten.
                        soTimeout = timeout
                        startHandshake()
                        soTimeout = 0
                    }
                }
            }
            val ssl = opened.getOrElse {
                if (reconnectAttempt != attempt) return@launch
                fail("Gerät nicht erreichbar. Ist es im selben WLAN?")
                return@launch
            }
            if (_state.value != State.Connecting || reconnectAttempt != attempt) {
                runCatching { ssl.close() }
                return@launch
            }
            socket = ssl
            output = ssl.outputStream
            lastReceived = System.currentTimeMillis()
            send(CastProtocol.CONNECTION_NS, CastProtocol.RECEIVER_ID, CastProtocol.connect())
            _state.value = State.Connected
            startTicks()
            if (attempt > 0 && pendingLoad == null) {
                // Zur laufenden Wiedergabe zurück, statt die App neu zu starten.
                send(CastProtocol.RECEIVER_NS, CastProtocol.RECEIVER_ID, CastProtocol.getStatus(nextRequestId()))
            } else {
                launchReceiverApp()
            }
            readLoop(ssl)
        }
    }

    fun load(request: CastProtocol.LoadRequest) {
        if (_state.value == State.Connected && transportId != null) sendLoad(request) else pendingLoad = request
    }

    /** Gleich kommt eine andere Folge: Befehle und Meldungen der alten gelten nicht mehr. */
    fun forgetMedia() {
        staleMediaSessionId = lastMediaSessionId
        mediaSessionId = null
        pendingPlayState = null
        pendingSeek = null
    }

    fun play() {
        if (mediaSessionId == null) pendingPlayState = "PLAY" else mediaCommand("PLAY")
    }

    fun pause() {
        if (mediaSessionId == null) pendingPlayState = "PAUSE" else mediaCommand("PAUSE")
    }

    fun seek(seconds: Double) {
        if (mediaSessionId == null) pendingSeek = seconds else mediaCommand("SEEK", seconds)
    }

    /** Lautstärke des Fernsehers (0…1). */
    fun setVolume(level: Double) {
        if (_state.value != State.Connected) return
        send(CastProtocol.RECEIVER_NS, CastProtocol.RECEIVER_ID, CastProtocol.setVolume(level, null, nextRequestId()))
    }

    fun setMuted(muted: Boolean) {
        if (_state.value != State.Connected) return
        send(CastProtocol.RECEIVER_NS, CastProtocol.RECEIVER_ID, CastProtocol.setVolume(null, muted, nextRequestId()))
    }

    /** Nachricht an den eigenen Web-Receiver; beim Standard-Player ignoriert. */
    fun sendControl(payload: String) {
        val transport = transportId ?: return
        if (_state.value != State.Connected || !hasControlChannel) return
        send(CastProtocol.CONTROL_NS, transport, payload)
    }

    /** Stoppt die Wiedergabe und schließt die Empfänger-App. */
    fun stop() {
        pendingLoad = null
        mediaCommand("STOP")
        sessionId?.let { send(CastProtocol.RECEIVER_NS, CastProtocol.RECEIVER_ID, CastProtocol.stopApp(it, nextRequestId())) }
        mediaSessionId = null
    }

    fun disconnect() {
        val ssl = socket
        val out = output
        val wasConnected = _state.value == State.Connected
        val transport = transportId
        socket = null
        output = null
        tickJob?.cancel()
        connectionJob?.cancel()
        writer.execute {
            if (wasConnected && out != null) runCatching {
                transport?.let { out.write(frame(CastProtocol.CONNECTION_NS, it, CastProtocol.close())) }
                out.write(frame(CastProtocol.CONNECTION_NS, CastProtocol.RECEIVER_ID, CastProtocol.close()))
                out.flush()
            }
            runCatching { ssl?.close() }
        }
        resetSession()
        _state.value = State.Idle
    }

    /** Endgültig aufräumen (Client wird nicht mehr benutzt). */
    fun release() {
        disconnect()
        writer.shutdown()
        scope.cancel()
    }

    // ---- Verbindung ----

    private suspend fun readLoop(ssl: SSLSocket) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val input = DataInputStream(ssl.inputStream.buffered())
                val prefix = ByteArray(4)
                while (isActive) {
                    input.readFully(prefix)
                    val length = CastMessage.frameLength(prefix)
                    if (length < 0 || length > CastMessage.MAX_FRAME) error("Ungültige Antwort vom Gerät")
                    val body = ByteArray(length)
                    input.readFully(body)
                    val message = CastMessage.decode(body) ?: continue
                    withContext(Dispatchers.Main) {
                        if (socket === ssl) {
                            lastReceived = System.currentTimeMillis()
                            handle(message)
                        }
                    }
                }
            }
        }
        if (socket !== ssl) return
        val error = result.exceptionOrNull()
        fail(
            when {
                error is IllegalStateException -> error.message ?: "Ungültige Antwort vom Gerät"
                error is java.io.EOFException -> "Verbindung vom Gerät geschlossen"
                else -> "Verbindung unterbrochen"
            },
        )
    }

    private fun startTicks() {
        tickJob?.cancel()
        tickJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                if (_state.value != State.Connected) continue
                if (System.currentTimeMillis() - lastReceived > CastProtocol.HEARTBEAT_TIMEOUT_MILLIS) {
                    fail("Gerät antwortet nicht mehr")
                    return@launch
                }
                tick++
                if (tick % CastProtocol.PING_INTERVAL_SECONDS == 0) {
                    send(CastProtocol.HEARTBEAT_NS, CastProtocol.RECEIVER_ID, CastProtocol.ping())
                }
                val transport = transportId
                if (transport != null && mediaSessionId != null) {
                    send(CastProtocol.MEDIA_NS, transport, CastProtocol.getStatus(nextRequestId()))
                }
            }
        }
    }

    private fun fail(message: String, canReconnect: Boolean = true) {
        if (_state.value != State.Connecting && _state.value != State.Connected) return
        val hadSession = transportId != null || reconnectAttempt > 0
        val ssl = socket
        socket = null
        output = null
        tickJob?.cancel()
        writer.execute { runCatching { ssl?.close() } }
        if (canReconnect && hadSession && reconnectAttempt < MAX_RECONNECTS) {
            // Kurzes WLAN-Loch: Der Fernseher spielt meist weiter, also zurückverbinden.
            val unsent = pendingLoad
            resetSession()
            pendingLoad = unsent
            reconnectAttempt += 1
            val attempt = reconnectAttempt
            _state.value = State.Connecting
            onConnectionLost?.invoke()
            scope.launch {
                delay(attempt * 1000L)
                if (_state.value == State.Connecting && socket == null && reconnectAttempt == attempt) openConnection()
            }
            return
        }
        reconnectAttempt = 0
        resetSession()
        _state.value = State.Failed(message)
    }

    private fun resetSession() {
        transportId = null
        sessionId = null
        mediaSessionId = null
        lastDuration = null
        pendingLoad = null
        pendingPlayState = null
        pendingSeek = null
        lastMediaSessionId = null
        staleMediaSessionId = null
        awaitsRejoinStatus = false
        setControlChannel(false)
    }

    private fun setControlChannel(available: Boolean) {
        if (hasControlChannel == available) return
        hasControlChannel = available
        onControlChannel?.invoke(available)
    }

    private fun launchReceiverApp() {
        send(CastProtocol.RECEIVER_NS, CastProtocol.RECEIVER_ID, CastProtocol.launch(launchedAppId, nextRequestId()))
    }

    // ---- Eingehend ----

    private fun handle(message: CastMessage) {
        when (val incoming = CastProtocol.incoming(message, launchedAppId) ?: return) {
            is Incoming.Ping -> send(CastProtocol.HEARTBEAT_NS, incoming.from, CastProtocol.pong())
            Incoming.Closed -> fail("Gerät hat die Verbindung beendet", canReconnect = false)
            is Incoming.Receiver -> onReceiverStatus(incoming.status)
            Incoming.LaunchError -> if (launchedAppId != CastProtocol.DEFAULT_MEDIA_RECEIVER_APP_ID) {
                // Eigener Empfänger unbekannt, nicht veröffentlicht oder auf dem Gerät nicht erlaubt.
                launchedAppId = CastProtocol.DEFAULT_MEDIA_RECEIVER_APP_ID
                onNotice?.invoke(CastProtocol.FALLBACK_NOTICE)
                launchReceiverApp()
            } else {
                fail("Cast-App konnte nicht gestartet werden")
            }
            is Incoming.Media -> {
                val status = incoming.status
                val id = status.mediaSessionId
                if (id != null) {
                    if (id == staleMediaSessionId) return
                    lastMediaSessionId = id
                    val isNew = mediaSessionId == null
                    mediaSessionId = id
                    if (isNew && status.playerState != "IDLE") sendPendingCommands()
                }
                awaitsRejoinStatus = false
                status.duration?.let { lastDuration = it }
                if (status.isOver) mediaSessionId = null
                onMediaStatus?.invoke(status.copy(duration = lastDuration))
            }
            Incoming.NoMedia -> if (awaitsRejoinStatus) {
                awaitsRejoinStatus = false
                onMediaStatus?.invoke(MediaStatus(null, "IDLE", 0.0, lastDuration, "CANCELLED"))
            }
            Incoming.MediaError -> {
                mediaSessionId = null
                onMediaStatus?.invoke(MediaStatus(null, "IDLE", 0.0, lastDuration, "ERROR"))
            }
        }
    }

    private fun onReceiverStatus(status: CastProtocol.ReceiverStatus) {
        status.volume?.let { onVolume?.invoke(it, status.muted) }
        val app = status.app
        if (app == null) {
            // Nach dem Wiederverbinden: Von uns läuft nichts mehr.
            val sessionGone = reconnectAttempt > 0 && transportId == null && pendingLoad == null
            if (transportId != null || sessionGone) {
                reconnectAttempt = 0
                // Die Empfänger-App wurde beendet (Stopp, Fernbedienung, anderes Gerät).
                transportId = null
                sessionId = null
                mediaSessionId = null
                setControlChannel(false)
                onMediaStatus?.invoke(MediaStatus(null, "IDLE", 0.0, lastDuration, "CANCELLED"))
            }
            return
        }
        setControlChannel(app.hasControlChannel)
        sessionId = app.sessionId
        if (transportId != app.transportId) {
            transportId = app.transportId
            mediaSessionId = null
            send(CastProtocol.CONNECTION_NS, app.transportId, CastProtocol.connect())
            val rejoined = reconnectAttempt > 0
            reconnectAttempt = 0
            val pending = pendingLoad
            if (pending != null) {
                pendingLoad = null
                sendLoad(pending)
            } else if (rejoined) {
                awaitsRejoinStatus = true
                send(CastProtocol.MEDIA_NS, app.transportId, CastProtocol.getStatus(nextRequestId()))
                onReconnected?.invoke()
            }
        }
    }

    // ---- Ausgehend ----

    private fun sendLoad(request: CastProtocol.LoadRequest) {
        val transport = transportId ?: run { pendingLoad = request; return }
        mediaSessionId = null
        lastDuration = null
        send(CastProtocol.MEDIA_NS, transport, CastProtocol.load(request, nextRequestId()))
        send(CastProtocol.MEDIA_NS, transport, CastProtocol.getStatus(nextRequestId()))
    }

    private fun sendPendingCommands() {
        pendingSeek?.let { pendingSeek = null; seek(it) }
        pendingPlayState?.let { pendingPlayState = null; mediaCommand(it) }
    }

    private fun mediaCommand(type: String, currentTime: Double? = null) {
        val transport = transportId ?: return
        val media = mediaSessionId ?: return
        if (_state.value != State.Connected) return
        send(CastProtocol.MEDIA_NS, transport, CastProtocol.mediaCommand(type, media, nextRequestId(), currentTime))
    }

    private fun nextRequestId() = ++requestCounter

    private fun send(namespace: String, destination: String, payload: String) {
        val out = output ?: return
        val data = frame(namespace, destination, payload)
        writer.execute {
            // Auch nach disconnect() noch senden, damit STOP/CLOSE vor dem Schließen ankommen.
            runCatching { out.write(data); out.flush() }
                .onFailure { if (output === out) scope.launch { if (output === out) fail("Verbindung unterbrochen") } }
        }
    }

    private fun frame(namespace: String, destination: String, payload: String) =
        CastMessage(CastProtocol.SENDER_ID, destination, namespace, payload).framed()

    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MILLIS = 20_000
        private const val RECONNECT_TIMEOUT_MILLIS = 8_000
        private const val MAX_RECONNECTS = 4
    }
}
