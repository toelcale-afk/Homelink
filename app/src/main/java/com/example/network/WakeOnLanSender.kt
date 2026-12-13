package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object WakeOnLanSender {

    sealed class WolResult {
        data class Sent(val macAddress: String, val targets: List<String>) : WolResult()
        data class InvalidMac(val rawMac: String) : WolResult()
        data class Error(val message: String) : WolResult()
    }

    fun isValidMac(mac: String): Boolean {
        val cleaned = mac.trim().replace("-", ":").replace(".", ":")
        val regex = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
        return regex.matches(cleaned)
    }

    suspend fun sendMagicPacket(
        macAddress: String,
        broadcastAddress: String? = null
    ): WolResult = withContext(Dispatchers.IO) {
        val cleaned = macAddress.trim().replace("-", ":").replace(".", ":").uppercase()
        if (!isValidMac(cleaned)) {
            return@withContext WolResult.InvalidMac(macAddress)
        }

        val macBytes = cleaned.split(":").map { it.toInt(16).toByte() }.toByteArray()
        val magicPacket = ByteArray(6 + 16 * macBytes.size)
        for (i in 0 until 6) {
            magicPacket[i] = 0xFF.toByte()
        }
        for (i in 0 until 16) {
            System.arraycopy(macBytes, 0, magicPacket, 6 + i * macBytes.size, macBytes.size)
        }

        val targets = buildSet {
            add("255.255.255.255")
            if (!broadcastAddress.isNullOrBlank()) {
                add(broadcastAddress)
            }
        }.toList()

        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (target in targets) {
                    val address = InetAddress.getByName(target)
                    for (port in listOf(9, 7)) {
                        val packet = DatagramPacket(magicPacket, magicPacket.size, address, port)
                        socket.send(packet)
                    }
                }
            }
            WolResult.Sent(cleaned, targets)
        } catch (e: Exception) {
            WolResult.Error(e.message ?: "Failed to transmit Wake-on-LAN packet")
        }
    }
}
