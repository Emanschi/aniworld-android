package io.github.emanschi.aniworldandroid.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress

/**
 * Findet Google-Cast-Empfänger (Chromecast, Google TV, Nest …) im WLAN per mDNS/DNS-SD
 * (Gegenstück zu `CastDiscovery.swift`). Gefundene Dienste werden nacheinander aufgelöst,
 * weil ältere Android-Versionen nur eine Auflösung gleichzeitig erlauben.
 */
class CastDiscovery(context: Context) {
    data class Device(
        /** TXT „id“, sonst der Dienstname. */
        val id: String,
        /** TXT „fn“ (Anzeigename), sonst der Dienstname. */
        val name: String,
        /** TXT „md“ (Modell), z. B. „Chromecast“. */
        val model: String?,
        val host: InetAddress,
        val port: Int,
    )

    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()
    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null
    /** Aufgelöste Geräte nach Dienstname (ein Gerät kann mehrfach auftauchen, daher später nach id). */
    private val byService = linkedMapOf<String, Device>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    /** Startet die Suche; ein zweiter Aufruf während der Suche tut nichts. */
    fun start() {
        if (listener != null) return
        val newListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = onMain { _searching.value = true }
            override fun onDiscoveryStopped(serviceType: String) = onMain { _searching.value = false }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = onMain {
                if (listener === this) listener = null
                _searching.value = false
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) = onMain {
                if (listener !== this) return@onMain
                queue.removeAll { it.serviceName == info.serviceName }
                queue.addLast(info)
                resolveNext()
            }
            override fun onServiceLost(info: NsdServiceInfo) = onMain {
                if (byService.remove(info.serviceName) != null) publish()
            }
        }
        listener = newListener
        _searching.value = true
        runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, newListener) }
            .onFailure { listener = null; _searching.value = false }
    }

    fun stop() {
        val current = listener ?: return
        listener = null
        runCatching { nsd.stopServiceDiscovery(current) }
        queue.clear()
        byService.clear()
        _devices.value = emptyList()
        _searching.value = false
    }

    @Suppress("DEPRECATION") // resolveService gibt es auf allen Versionen ab API 26.
    private fun resolveNext() {
        if (resolving || listener == null) return
        val next = queue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = onMain {
                resolving = false
                resolveNext()
            }

            override fun onServiceResolved(info: NsdServiceInfo) = onMain {
                resolving = false
                if (listener != null) {
                    device(info)?.let { byService[info.serviceName] = it; publish() }
                }
                resolveNext()
            }
        })
    }

    private fun publish() {
        _devices.value = byService.values
            .distinctBy { it.id }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Device::name).thenBy { it.id })
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    companion object {
        const val SERVICE_TYPE = "_googlecast._tcp"

        @Suppress("DEPRECATION")
        private fun device(info: NsdServiceInfo): Device? {
            val host = info.host ?: return null
            fun txt(key: String) = info.attributes[key]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
            val service = info.serviceName?.takeIf { it.isNotBlank() }
            val id = txt("id") ?: service ?: return null
            return Device(
                id = id,
                name = txt("fn") ?: service ?: id,
                model = txt("md"),
                host = host,
                port = info.port.takeIf { it > 0 } ?: 8009,
            )
        }
    }
}
