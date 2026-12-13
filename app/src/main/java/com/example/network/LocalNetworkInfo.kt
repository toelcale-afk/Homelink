package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalNetworkSnapshot(
    val isConnected: Boolean = false,
    val transportLabel: String = "Offline",
    val isDirectCable: Boolean = false,
    val localIp: String? = null,
    val subnetPrefix: String? = null,
    val broadcastAddress: String? = null,
    val downstreamMbps: Int = 0,
    val upstreamMbps: Int = 0
)

object LocalNetworkInfo {

    fun inspect(context: Context): LocalNetworkSnapshot {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(activeNetwork)

        val isEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val downstreamMbps = (caps?.linkDownstreamBandwidthKbps ?: 0) / 1000
        val upstreamMbps = (caps?.linkUpstreamBandwidthKbps ?: 0) / 1000

        var localIp: String? = null
        var broadcastIp: String? = null

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val addr = ifAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress &&
                        (addr.isSiteLocalAddress || addr.isLinkLocalAddress)
                    ) {
                        localIp = addr.hostAddress
                        broadcastIp = ifAddr.broadcast?.hostAddress
                        break
                    }
                }
                if (localIp != null) break
            }
        } catch (_: Exception) {
        }

        val isDirectLinkSubnet = localIp?.startsWith("10.42.0.") == true ||
            localIp?.startsWith("169.254.") == true
        val isDirectCable = isEthernet || isDirectLinkSubnet

        val transportLabel = when {
            caps == null -> "Disconnected"
            isEthernet -> "Direct Ethernet"
            isDirectLinkSubnet -> "Direct Link (10.42 / Link-Local)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi LAN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            else -> "Active Link"
        }

        val subnetPrefix = localIp?.let { ip ->
            val parts = ip.split(".")
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}" else null
        }

        return LocalNetworkSnapshot(
            isConnected = caps != null,
            transportLabel = transportLabel,
            isDirectCable = isDirectCable,
            localIp = localIp,
            subnetPrefix = subnetPrefix,
            broadcastAddress = broadcastIp ?: subnetPrefix?.let { "$it.255" },
            downstreamMbps = downstreamMbps,
            upstreamMbps = upstreamMbps
        )
    }
}
