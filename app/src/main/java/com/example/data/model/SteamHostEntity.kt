package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "steam_hosts")
data class SteamHostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val ipAddress: String,
    val streamPort: Int = 8765,
    val inputPort: Int = 8766,
    val macAddress: String = "",
    val protocolName: String = StreamProtocol.HOMELINK_MJPEG.name,
    val customPath: String = "/stream",
    val lastLatencyMs: Int? = null,
    val lastConnectedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
) {
    val protocol: StreamProtocol
        get() = StreamProtocol.fromName(protocolName)

    fun buildStreamUrl(): String {
        val cleanIp = ipAddress.trim()
        val path = customPath.ifBlank { "/stream" }.let { if (it.startsWith("/")) it else "/$it" }
        return when (protocol) {
            StreamProtocol.HOMELINK_MJPEG -> "http://$cleanIp:$streamPort$path"
            StreamProtocol.SUNSHINE_WEB -> {
                val scheme = if (streamPort == 47990 || streamPort == 47984) "https" else "http"
                "$scheme://$cleanIp:$streamPort"
            }
            StreamProtocol.CUSTOM_MJPEG -> "http://$cleanIp:$streamPort$path"
        }
    }
}
