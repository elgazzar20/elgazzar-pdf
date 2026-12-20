package com.example.network

import com.example.data.NetworkSnapshot
import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {

    fun inspectNetwork(serverRunning: Boolean, serverPort: Int, pairingPin: String): NetworkSnapshot {
        var bestIp: String? = null
        var hotspotLikely = false
        var bestInterfaceName = "غير متصل"
        val foundIps = mutableListOf<String>()

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                try {
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name.orEmpty().lowercase()
                    val addrs = ni.inetAddresses?.toList().orEmpty()
                    for (addr in addrs) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            foundIps.add("$name:$ip")
                            val isAp = name.contains("ap") || name.contains("softap") ||
                                name.contains("swlan") || name.contains("p2p") ||
                                ip.startsWith("192.168.43.") || ip.startsWith("192.168.137.") ||
                                ip.startsWith("192.168.49.")
                            if (isAp) {
                                bestIp = ip
                                bestInterfaceName = name
                                hotspotLikely = true
                            } else if (bestIp == null && (name.contains("wlan") || name.contains("eth") || ip.startsWith("192.168.") || ip.startsWith("10."))) {
                                bestIp = ip
                                bestInterfaceName = name
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Ignore restricted/unreachable interfaces (e.g. cellular/VPN on Android 15)
                }
            }
        } catch (_: Exception) {
        }

        val gateway = bestIp?.let { ip ->
            val parts = ip.split(".")
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else "192.168.43.1"
        } ?: "192.168.43.1"

        return NetworkSnapshot(
            localIp = bestIp,
            hotspotGatewayIp = gateway,
            isHotspotLikely = hotspotLikely || (bestIp?.startsWith("192.168.43.") == true),
            interfaceSummary = if (foundIps.isEmpty()) "لا توجد شبكة محلية" else "$bestInterfaceName • ${bestIp ?: "-"}",
            serverRunning = serverRunning,
            serverPort = serverPort,
            pairingPin = pairingPin
        )
    }
}
