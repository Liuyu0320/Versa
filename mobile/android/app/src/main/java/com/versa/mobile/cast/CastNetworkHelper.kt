package com.versa.mobile.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address

/**
 * Android Wi-Fi utilities for reliable DLNA casting:
 * - Resolves the real Wi-Fi LAN IPv4 address (bypassing VPN TUN interfaces)
 * - Holds WifiManager.MulticastLock during SSDP device discovery so Android's
 *   Wi-Fi driver does not drop multicast discovery packets
 */
object CastNetworkHelper {

    /**
     * Returns the phone's active Wi-Fi private IPv4 address (e.g. "192.168.1.42"),
     * or "" if not connected to Wi-Fi. Explicitly ignores VPN networks so casting
     * keeps working while Clash / v2ray / WireGuard is active for YouTube/TikTok.
     */
    @Suppress("DEPRECATION")
    fun activeWifiIPv4(context: Context): String {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return ""
        val networks = runCatching { cm.allNetworks }.getOrNull().orEmpty()
        for (net in networks) {
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val lp = runCatching { cm.getLinkProperties(net) }.getOrNull() ?: continue
            for (la in lp.linkAddresses) {
                val addr = la.address
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    val host = addr.hostAddress.orEmpty()
                    if (host.isNotBlank() && !host.startsWith("198.18.") && !host.startsWith("198.19.")) {
                        return host
                    }
                }
            }
        }
        return ""
    }

    /**
     * Acquires a temporary WifiManager.MulticastLock for SSDP M-SEARCH discovery
     * and guarantees release even on cancellation or exception.
     */
    suspend fun <T> withMulticastLock(context: Context, block: suspend () -> T): T {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wm?.createMulticastLock("versa-dlna-ssdp")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        return try {
            block()
        } finally {
            runCatching {
                if (lock != null && lock.isHeld) lock.release()
            }
        }
    }
}
