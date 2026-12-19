package dev.wifivc.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The addresses of this phone and of the router on the current Wi-Fi. */
data class WifiState(val address: String, val router: String?)

/**
 * Keeps the app on the Wi-Fi. Android prefers mobile data when a Wi-Fi has no
 * internet, and our router never has any.
 */
@Singleton
class WifiLink @Inject constructor(@ApplicationContext private val context: Context) {
    private val networks = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val _state = MutableStateFlow<WifiState?>(null)
    private var users = 0

    /** Null without Wi-Fi. */
    val state: StateFlow<WifiState?> = _state

    private val callback = object : ConnectivityManager.NetworkCallback() {
        private var current: Network? = null

        override fun onAvailable(network: Network) {
            current = network
            // All sockets of the app, also those of the engine, use the Wi-Fi from now on.
            networks.bindProcessToNetwork(network)
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            if (network == current) _state.value = properties.toState()
        }

        override fun onLost(network: Network) {
            if (network != current) return
            current = null
            // The app stays bound to the lost Wi-Fi. Otherwise it would look for the group over mobile data.
            _state.value = null
        }
    }

    /** Every start needs its own [stop]. */
    @Synchronized
    fun start() {
        if (users++ > 0) return
        val anyWifi = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        networks.requestNetwork(anyWifi, callback)
    }

    @Synchronized
    fun stop() {
        if (--users > 0) return
        networks.unregisterNetworkCallback(callback)
        networks.bindProcessToNetwork(null)
        _state.value = null
    }

    /** Android tells about the Wi-Fi a little after [start]. Without one this goes on after [withinMs]. */
    suspend fun find(withinMs: Long) {
        withTimeoutOrNull(withinMs) { state.first { it != null } }
    }

    /** Does [work] on the Wi-Fi. Without one it goes on after a moment, and [state] is null. */
    suspend fun <T> use(work: suspend () -> T): T {
        start()
        try {
            find(FIND_MS)
            return work()
        } finally {
            stop()
        }
    }

    /** The signal of the Wi-Fi in dBm. */
    fun signal(): Int? {
        if (_state.value == null) return null
        @Suppress("DEPRECATION") // The new way reports changes too late, and this needs no permission.
        return wifi.connectionInfo.rssi.takeIf { it in -120..-1 }
    }

    fun batteryPercent(): Int? = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }

    private fun LinkProperties.toState(): WifiState? {
        val address = linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().firstOrNull() ?: return null
        val router = routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
        return WifiState(address.hostAddress.orEmpty(), router?.hostAddress)
    }

    private companion object {
        const val FIND_MS = 5_000L
    }
}
