package io.github.emanschi.aniworldandroid.cast

import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import android.content.Context
import io.github.emanschi.aniworldandroid.core.cast.CastProtocol
import io.github.emanschi.aniworldandroid.core.cast.CastProtocol.MediaStatus
import io.github.emanschi.aniworldandroid.core.cast.CastProxyRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Was die Oberfläche über die Cast-Sitzung wissen muss. */
data class CastUiState(
    val phase: Phase = Phase.Idle,
    val deviceId: String? = null,
    val deviceName: String = "Fernseher",
    val position: Double = 0.0,
    val duration: Double? = null,
    val isPaused: Boolean = false,
    val isBuffering: Boolean = false,
    /** Lautstärke des Fernsehers (0…1), sobald bekannt. */
    val volume: Double? = null,
    /** Der eigene Empfänger (AniWorld-Design) läuft, nicht Googles Standard-Player. */
    val usesCustomReceiver: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
) {
    enum class Phase { Idle, Connecting, Active }

    val isActive get() = phase != Phase.Idle
}

/** Was an den Fernseher geschickt wird: eine Netz-URL mit Headern oder ein Download aus dem Cache. */
data class CastSource(val url: String, val headers: Map<String, String>, val cached: Boolean)

/**
 * Eine Chromecast-Sitzung aus dem Player heraus (Gegenstück zu `CastController.swift`). Solange sie
 * aktiv ist, pausiert der lokale Player und die Bedienung geht an den Fernseher.
 */
class CastController(context: Context, private val proxy: CastStreamProxy, private val log: EventLog) {
    val discovery = CastDiscovery(context)

    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    /** Jeder Status vom Fernseher (Fortschritt). */
    var onStatus: ((MediaStatus) -> Unit)? = null
    /** Die Folge ist auf dem Fernseher zu Ende gelaufen. */
    var onFinished: (() -> Unit)? = null
    /** Casten wurde beendet oder ist abgebrochen; lokal an dieser Stelle weitermachen. */
    var onEnded: ((Double) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var client: CastClient? = null
    private var mediaLoaded = false
    private var lastVolumeSetAt = 0L
    private var volumeJob: Job? = null
    private var loadJob: Job? = null

    /** Was auf dem Fernseher läuft, um es neu zu laden, wenn das Handy im WLAN eine andere Adresse bekommt. */
    private data class Media(val source: CastSource, val title: String, val subtitle: String?, val imageUrl: String?, val origin: String? = null)
    private var media: Media? = null

    val isActive get() = _state.value.isActive

    fun begin(device: CastDiscovery.Device, source: CastSource, title: String, subtitle: String?, imageUrl: String?, startTime: Double, appId: String) {
        end(notify = false)
        _state.value = CastUiState(
            phase = CastUiState.Phase.Connecting,
            deviceId = device.id,
            deviceName = device.name,
            position = startTime,
            isBuffering = true,
        )
        mediaLoaded = false
        val newClient = CastClient(device, appId).apply {
            onMediaStatus = ::mediaStatusChanged
            onNotice = { text -> _state.update { it.copy(notice = text) } }
            onVolume = { level, _ -> receiverVolumeChanged(level) }
            onConnectionLost = {
                log.add(LogStep.CastReconnecting)
                _state.update { it.copy(isBuffering = true) }
            }
            onReconnected = { reloadIfAddressChanged() }
            onControlChannel = { available -> _state.update { it.copy(usesCustomReceiver = available) } }
        }
        client = newClient
        scope.launch {
            newClient.state.collect { s ->
                if (client !== newClient) return@collect
                when (s) {
                    is CastClient.State.Failed -> fail(s.message.ifEmpty { "Die Verbindung zum Fernseher ist abgebrochen." })
                    CastClient.State.Idle -> if (isActive && mediaLoaded) end(notify = true)
                    CastClient.State.Connected -> log.add(LogStep.CastConnected)
                    else -> Unit
                }
            }
        }
        newClient.connect()
        load(source, title, subtitle, imageUrl, startTime)
    }

    /** Schickt eine (neue) Folge an den laufenden Empfänger. */
    fun load(source: CastSource, title: String, subtitle: String?, imageUrl: String?, startTime: Double) {
        val current = client ?: return
        mediaLoaded = false
        media = Media(source, title, subtitle, imageUrl)
        _state.update { it.copy(isBuffering = true, isPaused = false, position = startTime, duration = null) }
        current.forgetMedia()
        loadJob?.cancel()
        loadJob = scope.launch {
            val url = withContext(proxyDispatcher) {
                runCatching { proxy.start() }.getOrElse { return@withContext Result.failure<String?>(it) }
                Result.success(proxy.publicUrl(source.url, source.headers, source.cached))
            }
            if (client !== current) return@launch
            val proxied = url.getOrElse {
                fail("Der Stream konnte nicht im WLAN bereitgestellt werden.")
                return@launch
            } ?: run {
                fail("Kein WLAN gefunden. Handy und Fernseher müssen im selben WLAN sein.")
                return@launch
            }
            media = media?.copy(origin = withContext(proxyDispatcher) { proxy.origin })
            current.load(
                CastProtocol.LoadRequest(proxied, CastProxyRules.contentType(source.url), title, subtitle, imageUrl, startTime, autoplay = true),
            )
        }
    }

    /**
     * Der Fernseher kennt nach einem WLAN-Wechsel nur die alte Adresse des Handys: die neue geben und an derselben
     * Stelle weiter. false, wenn sie gleich geblieben ist.
     */
    private fun reloadIfAddressChanged(): Boolean {
        val m = media ?: return false
        val old = m.origin ?: return false
        if (proxy.origin == old) return false
        load(m.source, m.title, m.subtitle, m.imageUrl, _state.value.position)
        return true
    }

    fun stop() {
        client?.stop()
        end(notify = true)
    }

    fun play() {
        _state.update { it.copy(isPaused = false) }
        client?.play()
    }

    fun pause() {
        _state.update { it.copy(isPaused = true) }
        client?.pause()
    }

    fun togglePlayPause() = if (_state.value.isPaused) play() else pause()

    fun seek(seconds: Double) {
        val target = seconds.coerceAtLeast(0.0)
        _state.update { it.copy(position = target, isBuffering = true) }
        client?.seek(target)
    }

    /** Lautstärke des Fernsehers; schnelle Änderungen (Schieberegler) werden gebündelt. */
    fun setVolume(level: Double) {
        val clamped = level.coerceIn(0.0, 1.0)
        _state.update { it.copy(volume = clamped) }
        lastVolumeSetAt = System.currentTimeMillis()
        volumeJob?.cancel()
        volumeJob = scope.launch {
            delay(120)
            client?.setVolume(_state.value.volume ?: clamped)
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }
    fun dismissError() = _state.update { it.copy(error = null) }

    fun sendSkip(to: Double, label: String) =
        client?.sendControl(CastProtocol.control("skip", mapOf("to" to to, "label" to label)))

    fun sendNextUp(title: String, seconds: Int) =
        client?.sendControl(CastProtocol.control("nextUp", mapOf("title" to title, "seconds" to seconds)))

    fun sendToast(text: String) = client?.sendControl(CastProtocol.control("toast", mapOf("text" to text)))

    private fun receiverVolumeChanged(level: Double) {
        // Kurz nach eigener Änderung nicht vom (älteren) Gerätestatus überschreiben lassen.
        if (_state.value.volume == null || System.currentTimeMillis() - lastVolumeSetAt > 1000) {
            _state.update { it.copy(volume = level) }
        }
    }

    private fun mediaStatusChanged(status: MediaStatus) {
        if (!isActive) return
        _state.update {
            it.copy(
                position = if (status.playerState != "IDLE") status.currentTime else it.position,
                duration = status.duration?.takeIf { d -> d > 0 } ?: it.duration,
            )
        }
        when (status.playerState) {
            "PLAYING", "PAUSED" -> {
                mediaLoaded = true
                _state.update {
                    it.copy(phase = CastUiState.Phase.Active, isPaused = status.playerState == "PAUSED", isBuffering = false)
                }
            }
            "BUFFERING" -> {
                // Der Fernseher hat die Folge und lädt sie: Das ist kein Verbinden mehr.
                mediaLoaded = true
                _state.update { it.copy(phase = CastUiState.Phase.Active, isBuffering = true) }
            }
            else -> {
                _state.update { it.copy(isBuffering = false) }
                when (status.idleReason) {
                    "FINISHED" -> {
                        onStatus?.invoke(status)
                        onFinished?.invoke()
                        return
                    }
                    "ERROR" -> {
                        if (reloadIfAddressChanged()) return
                        fail("Der Fernseher konnte diesen Stream nicht abspielen. Versuch einen anderen Hoster.")
                        return
                    }
                    "CANCELLED", "INTERRUPTED" -> if (mediaLoaded) {
                        end(notify = true)
                        return
                    }
                }
            }
        }
        onStatus?.invoke(status)
    }

    private fun fail(message: String) {
        val last = _state.value.position
        val wasActive = isActive
        log.addError(LogStep.CastFailed, null)
        teardown()
        _state.value = CastUiState(error = message)
        if (wasActive) onEnded?.invoke(last)
    }

    private fun end(notify: Boolean) {
        val wasActive = isActive
        val last = _state.value.position
        teardown()
        _state.value = CastUiState()
        if (notify && wasActive) onEnded?.invoke(last)
    }

    private fun teardown() {
        // Erst lösen, dann schließen: so löst das „Idle“ des alten Clients nichts mehr aus.
        val old = client
        client = null
        old?.let {
            it.onMediaStatus = null
            it.onNotice = null
            it.onVolume = null
            it.onControlChannel = null
            it.onConnectionLost = null
            it.onReconnected = null
            it.release()
        }
        volumeJob?.cancel()
        loadJob?.cancel()
        loadJob = null
        media = null
        mediaLoaded = false
        // Den Server im WLAN braucht jetzt niemand mehr.
        if (old != null) CoroutineScope(proxyDispatcher).launch { runCatching { proxy.stop() } }
    }

    /** Player wird geschlossen: Fernseher stoppen und alles freigeben. */
    fun shutdown() {
        if (isActive) client?.stop()
        onEnded = null
        onFinished = null
        onStatus = null
        teardown()
        _state.value = CastUiState()
        discovery.stop()
        scope.cancel()
    }

    private companion object {
        /** Starten und Stoppen des Proxys strikt nacheinander, auch wenn zwei Player ineinander übergehen. */
        val proxyDispatcher = Dispatchers.IO.limitedParallelism(1)
    }
}
