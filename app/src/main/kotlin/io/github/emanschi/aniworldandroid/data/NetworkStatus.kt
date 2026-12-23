package io.github.emanschi.aniworldandroid.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Aktuelle Verbindung. [isMetered] gilt für mobile Daten, aber auch für einen Hotspot. */
data class NetworkState(val isOnline: Boolean, val isMetered: Boolean, val isCellular: Boolean) {
    /** Hier kostet Streamen Datenvolumen. */
    val usesMobileData: Boolean get() = isOnline && (isMetered || isCellular)
}

/** Beobachtet die Verbindung (Gegenstück zu `NetworkStatus` unter iOS). */
class NetworkStatus(context: Context) {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(read(manager.getNetworkCapabilities(manager.activeNetwork)))
    val state: StateFlow<NetworkState> = _state.asStateFlow()
    val current: NetworkState get() = _state.value

    init {
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    _state.value = read(caps)
                }

                override fun onLost(network: Network) {
                    _state.value = read(null)
                }
            })
        }
    }

    private fun read(caps: NetworkCapabilities?): NetworkState = NetworkState(
        isOnline = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        isMetered = caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
    )
}
