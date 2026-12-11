package com.example.server

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

object NetworkUtils {

    /**
     * Finds the most likely local Wi-Fi / LAN IPv4 address.
     * Prefers 192.168.x.x, then 10.x.x.x, then 172.16-31.x.x,
     * then any non-loopback IPv4 address, and falls back to "127.0.0.1".
     */
    fun getLocalIpAddress(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            val candidateIps = mutableListOf<String>()

            for (networkInterface in interfaces) {
                if (!networkInterface.isUp || networkInterface.isLoopback) continue

                val addresses = Collections.list(networkInterface.inetAddresses)
                for (address in addresses) {
                    if (!address.isLoopbackAddress && address is Inet4Address) {
                        val hostAddress = address.hostAddress ?: continue
                        // Priority 1: standard local subnet
                        if (hostAddress.startsWith("192.168.")) {
                            return hostAddress
                        }
                        candidateIps.add(hostAddress)
                    }
                }
            }

            // Priority 2: 10.x or 172.x subnets
            val classAOrB = candidateIps.firstOrNull { it.startsWith("10.") || it.startsWith("172.") }
            if (classAOrB != null) return classAOrB

            // Priority 3: any other non-loopback
            if (candidateIps.isNotEmpty()) return candidateIps.first()

        } catch (e: Exception) {
            e.printStackTrace()
        }
        return "127.0.0.1"
    }

    fun buildServerUrl(ip: String, httpPort: Int, token: String? = null): String {
        val base = "http://$ip:$httpPort"
        return if (!token.isNullOrBlank()) "$base/?token=$token" else base
    }
}
