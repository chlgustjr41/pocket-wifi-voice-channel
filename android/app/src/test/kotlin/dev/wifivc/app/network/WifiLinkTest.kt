package dev.wifivc.app.network

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
class WifiLinkTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val networks = context.getSystemService(ConnectivityManager::class.java)
    private val link = WifiLink(context)
    private val home = ShadowNetwork.newInstance(1)
    private val slope = ShadowNetwork.newInstance(2)

    private fun android() = shadowOf(networks).networkCallbacks.single()

    @Test
    fun `out of range the app does not change to mobile data`() {
        link.start()
        android().onAvailable(slope)
        assertEquals(slope, networks.boundNetworkForProcess)
        android().onLost(slope)
        assertEquals(slope, networks.boundNetworkForProcess)
        assertNull(link.state.value)
    }

    @Test
    fun `the app follows to another Wi-Fi`() {
        link.start()
        android().onAvailable(home)
        android().onAvailable(slope)
        android().onLost(home)
        assertEquals(slope, networks.boundNetworkForProcess)
    }

    @Test
    fun `the app is free again when nobody needs the Wi-Fi`() {
        link.start()
        link.start()
        android().onAvailable(slope)
        link.stop()
        assertEquals(slope, networks.boundNetworkForProcess)
        link.stop()
        assertNull(networks.boundNetworkForProcess)
    }
}
