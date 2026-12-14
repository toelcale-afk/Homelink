package com.example.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Low-latency UDP controller input forwarder using an ordered single-consumer Channel
 * so high-frequency 120Hz trackpad/mouse and keyboard events never reorder or spawn
 * per-event coroutine overhead, with optional HL1E authenticated encryption.
 */
class UdpInputForwarder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: DatagramSocket? = null
    private var targetAddress: InetAddress? = null
    private var targetPort: Int = 8766
    private var senderJob: Job? = null
    private var outboundChannel: Channel<ByteArray>? = null

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    var isEncrypted: Boolean = false
        private set

    @Volatile
    var activeEndpointLabel: String = ""
        private set

    @Volatile
    private var encryptionKeyBytes: ByteArray? = null

    // Strictly increasing per-packet sequence number. The host drops any packet whose seq is not
    // higher than the last one it accepted, so captured packets cannot be replayed. Seeded from the
    // clock so a restarted forwarder using the same paired key still sends higher numbers.
    private val sequence = AtomicLong(0L)

    fun start(hostIp: String, inputPort: Int, udpKeyHex: String? = null) {
        stop()
        val cleanIp = hostIp.trim()
        if (cleanIp.isBlank()) return
        val parsedKey = udpKeyHex?.takeIf { it.isNotBlank() }?.let {
            runCatching { HomeLinkCrypto.hexToBytes(it) }.getOrNull()
        }
        val channel = Channel<ByteArray>(capacity = 96, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        outboundChannel = channel
        sequence.set(System.currentTimeMillis() * 1000L)
        senderJob = scope.launch {
            try {
                val addr = InetAddress.getByName(cleanIp)
                val sock = DatagramSocket().apply {
                    // DSCP EF: Wi-Fi (WMM) sends input in its fastest queue, ahead of the video stream
                    runCatching { trafficClass = 0xB8 }
                }
                targetAddress = addr
                targetPort = inputPort
                socket = sock
                encryptionKeyBytes = parsedKey
                isEncrypted = parsedKey != null
                activeEndpointLabel = "$cleanIp:$inputPort"
                isActive = true

                for (payload in channel) {
                    try {
                        val packet = DatagramPacket(payload, payload.size, addr, inputPort)
                        sock.send(packet)
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
                isActive = false
                isEncrypted = false
                encryptionKeyBytes = null
                activeEndpointLabel = ""
            }
        }
    }

    fun sendMouseMove(normalizedX: Float, normalizedY: Float) {
        val x = normalizedX.coerceIn(0f, 1f)
        val y = normalizedY.coerceIn(0f, 1f)
        sendPayload("""{"t":"mouse_move","x":${String.format(Locale.US, "%.4f", x)},"y":${String.format(Locale.US, "%.4f", y)}}""")
    }

    fun sendMouseRelative(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        sendPayload("""{"t":"mouse_rel","dx":$dx,"dy":$dy}""")
    }

    fun sendMouseScroll(delta: Int) {
        if (delta == 0) return
        sendPayload("""{"t":"mouse_scroll","d":$delta}""")
    }

    fun sendMouseButton(button: Int, pressed: Boolean) {
        sendPayload("""{"t":"mouse_btn","b":$button,"p":${if (pressed) 1 else 0}}""")
    }

    fun sendKey(keyName: String, pressed: Boolean) {
        val safeKey = keyName.filter { it.isLetterOrDigit() || it == '_' || it == '+' }
        sendPayload("""{"t":"key","k":"$safeKey","p":${if (pressed) 1 else 0}}""")
    }

    fun sendKeyTap(keyName: String) {
        val safeKey = keyName.filter { it.isLetterOrDigit() || it == '_' || it == '+' }
        sendPayload("""{"t":"key_tap","k":"$safeKey"}""")
    }

    fun sendGamepadButton(button: String, pressed: Boolean) {
        val safeBtn = button.filter { it.isLetterOrDigit() || it == '_' }
        sendPayload("""{"t":"pad_btn","b":"$safeBtn","p":${if (pressed) 1 else 0}}""")
    }

    fun sendGamepadAxis(axis: String, value: Float) {
        val safeAxis = axis.filter { it.isLetterOrDigit() || it == '_' }
        sendPayload("""{"t":"pad_axis","a":"$safeAxis","v":${String.format(Locale.US, "%.3f", value.coerceIn(-1f, 1f))}}""")
    }

    private fun sendPayload(json: String) {
        if (!isActive) return
        val channel = outboundChannel ?: return
        val sequenced = "{\"seq\":${sequence.incrementAndGet()}," + json.substring(1)
        val rawBytes = sequenced.toByteArray(Charsets.UTF_8)
        val key = encryptionKeyBytes
        val data = if (key != null) HomeLinkCrypto.encryptUdpPacket(rawBytes, key) else rawBytes
        channel.trySend(data)
    }

    fun stop() {
        isActive = false
        isEncrypted = false
        encryptionKeyBytes = null
        activeEndpointLabel = ""
        outboundChannel?.close()
        outboundChannel = null
        senderJob?.cancel()
        senderJob = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        targetAddress = null
    }
}
