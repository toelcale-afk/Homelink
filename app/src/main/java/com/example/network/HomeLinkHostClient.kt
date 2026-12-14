package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class LinuxHostStatus(
    val ipAddress: String,
    val hostname: String,
    val encoder: String,
    val hasH264: Boolean,
    val hasAudio: Boolean = true,
    val width: Int,
    val height: Int,
    val apiPort: Int,
    val h264Port: Int,
    val audioPort: Int = 47994,
    val inputPort: Int,
    val isPaired: Boolean,
    val isTlsEnabled: Boolean = false,
    val certSha256: String = "",
    val latencyMs: Int = 1
)

data class PairedHostSession(
    val ipAddress: String,
    val hostname: String,
    val sessionToken: String,
    val udpKeyHex: String,
    val isTlsEnabled: Boolean,
    val certSha256: String
)

data class RemoteAppEntry(
    val id: String,
    val name: String
)

sealed class PairHostResult {
    data class Paired(val session: PairedHostSession) : PairHostResult()
    data class Rejected(val message: String) : PairHostResult()
    data class Error(val message: String) : PairHostResult()
}

/**
 * Moonlight-style client API talking to our clickable HomeLink Host Steam App (:47995)
 * over TLS (HTTPS with SHA-256 certificate pinning + 256-bit session tokens)
 * plus listening for automatic LAN / 1-foot Direct Ethernet discovery beacons (:47998).
 */
class HomeLinkHostClient {

    companion object {
        const val DEFAULT_API_PORT = 47995
        const val DEFAULT_H264_PORT = 47996
        const val DEFAULT_AUDIO_PORT = 47994
        const val DEFAULT_INPUT_PORT = 47997
        const val DISCOVERY_UDP_PORT = 47998
    }

    private fun openConnection(
        ipAddress: String,
        apiPort: Int,
        path: String,
        useTls: Boolean,
        expectedCertSha256: String? = null,
        onObservedCertSha256: ((String) -> Unit)? = null,
        sessionToken: String? = null,
        timeoutMs: Int = 1800
    ): HttpURLConnection {
        val scheme = if (useTls) "https" else "http"
        val conn = URL("$scheme://${ipAddress.trim()}:$apiPort$path").openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        if (!sessionToken.isNullOrBlank()) {
            conn.setRequestProperty("X-HomeLink-Token", sessionToken)
        }
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = HomeLinkCrypto.createPinnedSslSocketFactory(
                expectedSha256Hex = expectedCertSha256,
                onCertFingerprint = onObservedCertSha256
            )
            conn.hostnameVerifier = HomeLinkCrypto.permissiveHostnameVerifier
        }
        return conn
    }

    suspend fun fetchStatus(
        ipAddress: String,
        apiPort: Int = DEFAULT_API_PORT,
        sessionToken: String? = null,
        expectedCertSha256: String? = null
    ): LinuxHostStatus? = withContext(Dispatchers.IO) {
        val cleanIp = ipAddress.trim()
        if (cleanIp.isBlank()) return@withContext null

        // Try TLS (HTTPS) first; fall back to HTTP only if the host does not have openssl/TLS active.
        // The plain-HTTP fallback never carries the session token, and pairing refuses to run over it.
        fetchStatusInternal(cleanIp, apiPort, useTls = true, sessionToken = sessionToken, expectedCertSha256 = expectedCertSha256)
            ?: if (expectedCertSha256.isNullOrBlank()) {
                fetchStatusInternal(cleanIp, apiPort, useTls = false, sessionToken = null, expectedCertSha256 = null)
            } else {
                null
            }
    }

    private fun fetchStatusInternal(
        cleanIp: String,
        apiPort: Int,
        useTls: Boolean,
        sessionToken: String?,
        expectedCertSha256: String?
    ): LinuxHostStatus? {
        val t0 = System.nanoTime()
        var observedSha = ""
        return try {
            val conn = openConnection(
                ipAddress = cleanIp,
                apiPort = apiPort,
                path = "/api/status",
                useTls = useTls,
                expectedCertSha256 = expectedCertSha256,
                onObservedCertSha256 = { observedSha = it },
                sessionToken = sessionToken,
                timeoutMs = 1500
            ).apply {
                requestMethod = "GET"
            }
            if (conn.responseCode != 200) return null
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val rtt = ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
            val obj = JSONObject(text)
            val reportedSha = obj.optString("cert_sha256", "")
            LinuxHostStatus(
                ipAddress = cleanIp,
                hostname = obj.optString("hostname", cleanIp),
                encoder = obj.optString("encoder", "libx264"),
                hasH264 = obj.optBoolean("has_h264", true),
                hasAudio = obj.optBoolean("has_audio", true),
                width = obj.optInt("width", 1920),
                height = obj.optInt("height", 1080),
                apiPort = apiPort,
                h264Port = obj.optInt("h264_port", DEFAULT_H264_PORT),
                audioPort = obj.optInt("audio_port", DEFAULT_AUDIO_PORT),
                inputPort = obj.optInt("input_port", DEFAULT_INPUT_PORT),
                isPaired = obj.optBoolean("paired", false),
                isTlsEnabled = useTls || obj.optBoolean("tls", false),
                certSha256 = observedSha.ifBlank { reportedSha },
                latencyMs = rtt
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun pairWithPin(
        ipAddress: String,
        pin: String,
        apiPort: Int = DEFAULT_API_PORT,
        useTls: Boolean = true,
        expectedCertSha256: String? = null
    ): PairHostResult = withContext(Dispatchers.IO) {
        val cleanIp = ipAddress.trim()
        if (!useTls) {
            // Never send the PIN (or receive the session token and input key) in plain text.
            return@withContext PairHostResult.Error(
                "HomeLink Host at $cleanIp isn't using encryption (TLS), so the PIN wasn't sent. " +
                    "Install openssl on your Steam Machine and restart HomeLink Host."
            )
        }
        var observedSha = ""
        try {
            val conn = openConnection(
                ipAddress = cleanIp,
                apiPort = apiPort,
                path = "/api/pair",
                useTls = useTls,
                expectedCertSha256 = expectedCertSha256,
                onObservedCertSha256 = { observedSha = it },
                timeoutMs = 2500
            ).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject().put("pin", pin.trim()).toString()
            OutputStreamWriter(conn.outputStream).use { it.write(payload) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } }.orEmpty()
            val obj = runCatching { JSONObject(text) }.getOrNull()
            if (code == 200 && obj?.optBoolean("paired") == true) {
                PairHostResult.Paired(
                    PairedHostSession(
                        ipAddress = cleanIp,
                        hostname = obj.optString("hostname", cleanIp),
                        sessionToken = obj.optString("session_token", ""),
                        udpKeyHex = obj.optString("udp_key", ""),
                        isTlsEnabled = useTls || obj.optBoolean("tls", false),
                        certSha256 = observedSha.ifBlank { obj.optString("cert_sha256", "") }
                    )
                )
            } else {
                PairHostResult.Rejected(obj?.optString("error", "Invalid 4-digit PIN") ?: "Invalid PIN")
            }
        } catch (e: Exception) {
            PairHostResult.Error(e.message ?: "Could not reach HomeLink Host at $cleanIp:$apiPort")
        }
    }

    suspend fun fetchApps(
        ipAddress: String,
        apiPort: Int = DEFAULT_API_PORT,
        useTls: Boolean = true,
        expectedCertSha256: String? = null
    ): List<RemoteAppEntry> = withContext(Dispatchers.IO) {
        try {
            val conn = openConnection(
                ipAddress = ipAddress,
                apiPort = apiPort,
                path = "/api/apps",
                useTls = useTls,
                expectedCertSha256 = expectedCertSha256,
                timeoutMs = 1500
            )
            if (conn.responseCode != 200) return@withContext defaultApps()
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val arr = JSONObject(text).optJSONArray("apps") ?: return@withContext defaultApps()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    add(RemoteAppEntry(item.optString("id"), item.optString("name")))
                }
            }.ifEmpty { defaultApps() }
        } catch (_: Exception) {
            defaultApps()
        }
    }

    suspend fun launchApp(
        ipAddress: String,
        appId: String,
        apiPort: Int = DEFAULT_API_PORT,
        sessionToken: String? = null,
        useTls: Boolean = true,
        expectedCertSha256: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val conn = openConnection(
                ipAddress = ipAddress,
                apiPort = apiPort,
                path = "/api/launch",
                useTls = useTls,
                expectedCertSha256 = expectedCertSha256,
                sessionToken = sessionToken,
                timeoutMs = 2000
            ).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            OutputStreamWriter(conn.outputStream).use {
                it.write(JSONObject().put("id", appId).toString())
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Listens on UDP :47998 for HomeLink Linux Host discovery beacons AND probes direct cable 10.42.0.1.
     */
    fun listenForLinuxHosts(durationMs: Long = 5000L): Flow<LinuxHostStatus> = flow {
        val seen = HashSet<String>()

        // Immediately probe the router-free addresses: direct Ethernet cable (10.42.0.1) and the
        // Steam Machine's own Wi-Fi hotspot (10.43.0.1)
        for (directIp in listOf("10.42.0.1", "10.43.0.1")) {
            fetchStatus(directIp, DEFAULT_API_PORT)?.let { direct ->
                if (seen.add(direct.ipAddress)) emit(direct)
            }
        }

        val endTime = System.currentTimeMillis() + durationMs
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(DISCOVERY_UDP_PORT))
                soTimeout = 600
            }
            val buf = ByteArray(2048)
            while (currentCoroutineContext().isActive && System.currentTimeMillis() < endTime) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val obj = JSONObject(msg)
                    if (obj.optString("app") == "HomeLinkHost") {
                        val ip = packet.address.hostAddress ?: obj.optString("ip")
                        if (!ip.isNullOrBlank() && seen.add(ip)) {
                            val liveStatus = fetchStatus(ip, obj.optInt("api_port", DEFAULT_API_PORT))
                                ?: LinuxHostStatus(
                                    ipAddress = ip,
                                    hostname = obj.optString("hostname", ip),
                                    encoder = obj.optString("encoder", "libx264"),
                                    hasH264 = true,
                                    width = obj.optInt("width", 1920),
                                    height = obj.optInt("height", 1080),
                                    apiPort = obj.optInt("api_port", DEFAULT_API_PORT),
                                    h264Port = obj.optInt("h264_port", DEFAULT_H264_PORT),
                                    audioPort = obj.optInt("audio_port", DEFAULT_AUDIO_PORT),
                                    inputPort = obj.optInt("input_port", DEFAULT_INPUT_PORT),
                                    hasAudio = obj.optBoolean("has_audio", true),
                                    isPaired = false,
                                    isTlsEnabled = obj.optBoolean("tls", false),
                                    certSha256 = obj.optString("cert_sha256", ""),
                                    latencyMs = 1
                                )
                            emit(liveStatus)
                        }
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun defaultApps(): List<RemoteAppEntry> = listOf(
        RemoteAppEntry("steam_big_picture", "Steam Big Picture"),
        RemoteAppEntry("desktop", "Linux Desktop"),
        RemoteAppEntry("steam_client", "Steam Library")
    )
}
