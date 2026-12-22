package dev.wifivc.app.network

import android.Manifest
import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import dev.wifivc.app.core.may
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The addresses of this phone and of the router on the current Wi-Fi. [prefix] is the length of the network part. */
data class WifiState(val address: String, val router: String?, val prefix: Int = 24)

/** Why the voice server cannot be there. */
enum class WifiProblem {
    NoWifi,

    /** The voice server belongs to another network. */
    OtherWifi,
}

/**
 * Compares addresses, because Android tells the name of the Wi-Fi only to apps
 * that may know the location. Null when all is well, or when [host] is a name.
 */
fun WifiState?.problemFor(host: String): WifiProblem? {
    if (this == null) return WifiProblem.NoWifi
    val (mine, theirs) = (address.toIpv4() ?: return null) to (host.toIpv4() ?: return null)
    val hidden = 32 - prefix.coerceIn(1, 32)
    return WifiProblem.OtherWifi.takeIf { mine shr hidden != theirs shr hidden }
}

/** Why Android does not tell the name of the Wi-Fi. */
enum class NameHidden { NotAllowed, LocationOff }

/** The Wi-Fi in words. [group] is the one where the voice channel was the last time. */
data class WifiView(
    val name: String? = null,
    val group: String? = null,
    val problem: WifiProblem? = null,
    val hidden: NameHidden? = null,
)

/** Two routers can use the same addresses. Then only the names show that this is the wrong one. */
internal fun wifiView(state: WifiState?, name: String?, host: String, group: String?, hidden: NameHidden?): WifiView {
    val otherName = name != null && group != null && name != group
    return WifiView(name, group, state.problemFor(host) ?: WifiProblem.OtherWifi.takeIf { otherName }, hidden.takeIf { name == null })
}

private fun String.toIpv4(): Long? {
    val parts = trim().split('.').map { part -> part.toLongOrNull()?.takeIf { it in 0..255 } ?: return null }
    return if (parts.size == 4) parts.fold(0L) { all, part -> all * 256 + part } else null
}

/**
 * Keeps the app on the Wi-Fi. Android prefers mobile data when a Wi-Fi has no
 * internet, and our router never has any.
 */
@Singleton
class WifiLink @Inject constructor(@ApplicationContext private val context: Context) {
    private val networks = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val location = context.getSystemService(LocationManager::class.java)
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

    /** The name of the Wi-Fi, or null when Android keeps it to itself. See [nameHidden]. */
    fun name(): String? {
        if (_state.value == null || nameHidden() != null) return null
        @Suppress("DEPRECATION") // The new way needs another callback for each permission change.
        val name = wifi.connectionInfo.ssid ?: return null
        return name.removeSurrounding("\"").takeUnless { it.isBlank() || it == UNKNOWN_NAME }
    }

    fun nameHidden(): NameHidden? = when {
        !context.may(Manifest.permission.ACCESS_FINE_LOCATION) -> NameHidden.NotAllowed
        !LocationManagerCompat.isLocationEnabled(location) -> NameHidden.LocationOff
        else -> null
    }

    /** The signal of the Wi-Fi in dBm. */
    fun signal(): Int? {
        if (_state.value == null) return null
        @Suppress("DEPRECATION") // The new way reports changes too late, and this needs no permission.
        return wifi.connectionInfo.rssi.takeIf { it in -120..-1 }
    }

    fun batteryPercent(): Int? = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }

    private fun LinkProperties.toState(): WifiState? {
        val address = linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val router = routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
        return WifiState(address.address.hostAddress.orEmpty(), router?.hostAddress, address.prefixLength)
    }

    private companion object {
        const val FIND_MS = 5_000L
        const val UNKNOWN_NAME = "<unknown ssid>"
    }
}
