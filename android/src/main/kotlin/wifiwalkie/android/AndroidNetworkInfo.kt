package wifiwalkie.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import java.net.Inet4Address

/** What the app shows about this phone's network. */
object AndroidNetworkInfo {
    /** This phone's IPv4 address on its current network, for its join code, or null if it has none. */
    fun localIpv4(context: Context): Inet4Address? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val link = connectivity.getLinkProperties(connectivity.activeNetwork) ?: return null
        return link.linkAddresses
            .map { it.address }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress }
    }

    /**
     * The Wi-Fi network's name, or null if it's unknown. Android only tells apps
     * with location permission (and with location turned on), so without it the
     * app simply doesn't show the name.
     */
    @Suppress("DEPRECATION")   // the replacement needs a network callback for the same answer
    fun wifiName(context: Context): String? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val ssid = context.getSystemService(WifiManager::class.java).connectionInfo?.ssid ?: return null
        if (ssid == WifiManager.UNKNOWN_SSID || ssid.isBlank()) return null
        return ssid.removeSurrounding("\"")
    }
}
