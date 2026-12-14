package com.example.network

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import org.json.JSONObject
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.ssl.SSLSocket

sealed class H264StreamTelemetry {
    data object Connecting : H264StreamTelemetry()
    data class Live(
        val fps: Int,
        val bitrateMbps: Double,
        val width: Int,
        val height: Int,
        val isEncrypted: Boolean,
        /** Average time from a frame arriving on this device to it being shown, in ms. */
        val decodeLatencyMs: Int = 0,
        /** Share of video packets lost for good (after error repair) in the last second; UDP only. */
        val lossPercent: Double = 0.0,
        val isUdp: Boolean = false
    ) : H264StreamTelemetry()

    data class Error(val message: String) : H264StreamTelemetry()
}

/**
 * Zero-allocation reusable Annex-B H.264 NAL unit splitter tuned for 1080p60 streams.
 * Handles both 3-byte (0x00 0x00 0x01) and 4-byte (0x00 0x00 0x00 0x01) start codes split
 * across arbitrary TCP recv chunk boundaries, and detects SPS (7) / PPS (8) codec config NALs.
 */
class AnnexBNalParser(initialCapacityBytes: Int = 512 * 1024) {
    private var buf = ByteArray(initialCapacityBytes)
    private var size = 0
    private var zeros = 0
    private var hasStarted = false

    fun feed(
        chunk: ByteArray,
        length: Int,
        onNalUnit: (data: ByteArray, length: Int, isCodecConfig: Boolean) -> Unit
    ) {
        for (i in 0 until length) {
            val b = chunk[i].toInt() and 0xFF
            if (b == 0x00) {
                zeros++
                appendByte(0x00)
            } else if (b == 0x01 && zeros >= 2) {
                val startCodeLen = if (zeros >= 3) 4 else 3
                val payloadEnd = (size - (startCodeLen - 1)).coerceAtLeast(0)
                if (hasStarted && payloadEnd > 4) {
                    val nalType = buf[4].toInt() and 0x1F
                    val isConfig = (nalType == 7 || nalType == 8)
                    onNalUnit(buf, payloadEnd, isConfig)
                }
                // Reset buffer with normalized 4-byte Annex-B start code
                buf[0] = 0x00
                buf[1] = 0x00
                buf[2] = 0x00
                buf[3] = 0x01
                size = 4
                hasStarted = true
                zeros = 0
            } else {
                zeros = 0
                if (hasStarted) {
                    appendByte(b.toByte())
                }
            }
        }
    }

    fun flush(onNalUnit: (data: ByteArray, length: Int, isCodecConfig: Boolean) -> Unit) {
        if (hasStarted && size > 4) {
            val nalType = buf[4].toInt() and 0x1F
            val isConfig = (nalType == 7 || nalType == 8)
            onNalUnit(buf, size, isConfig)
        }
        size = 0
        zeros = 0
        hasStarted = false
    }

    private fun appendByte(value: Byte) {
        if (size >= buf.size) {
            buf = buf.copyOf(buf.size * 2)
        }
        buf[size++] = value
    }
}

/**
 * Groups Annex-B NAL units into what a decoder needs: the SPS + PPS (once both have arrived) and
 * whole frames (access units), starting at the first keyframe. SEI and other NAL types are dropped.
 * A slice whose first_mb_in_slice is 0 starts a new frame, so multi-slice frames stay together.
 */
class H264FrameAssembler(
    private val onConfig: (sps: ByteArray, pps: ByteArray) -> Unit,
    private val onFrame: (bytes: ByteArray, isKeyFrame: Boolean) -> Unit
) {
    private var sps: ByteArray? = null
    private var configSent = false
    private var seenKeyframe = false
    private val frame = java.io.ByteArrayOutputStream(512 * 1024)
    private var frameHasSlice = false
    private var frameIsKey = false

    val hasConfig: Boolean get() = configSent
    val hasKeyframe: Boolean get() = seenKeyframe

    fun onNalUnit(nalData: ByteArray, nalLen: Int) {
        if (nalLen <= 4) return
        when (val nalType = nalData[4].toInt() and 0x1F) {
            7 -> { // SPS
                endFrame()
                sps = nalData.copyOfRange(0, nalLen)
            }
            8 -> { // PPS: with the SPS, enough to start the decoder
                endFrame()
                val spsBytes = sps
                if (!configSent && spsBytes != null) {
                    configSent = true
                    onConfig(spsBytes, nalData.copyOfRange(0, nalLen))
                }
            }
            1, 5 -> { // slice
                val startsFrame = nalLen > 5 && (nalData[5].toInt() and 0x80) != 0
                if (startsFrame && frameHasSlice) endFrame()
                frame.write(nalData, 0, nalLen)
                frameHasSlice = true
                if (nalType == 5) frameIsKey = true
            }
            9 -> endFrame() // access unit delimiter
            else -> Unit
        }
    }

    /** Emits the frame being collected, if it can be decoded yet. */
    fun endFrame() {
        if (frameHasSlice && configSent && (seenKeyframe || frameIsKey)) {
            if (frameIsKey) seenKeyframe = true
            onFrame(frame.toByteArray(), frameIsKey)
        }
        frame.reset()
        frameHasSlice = false
        frameIsKey = false
    }
}

/**
 * Hardware-accelerated 1080p60 H.264 (AVC) low-latency stream receiver (Moonlight-style).
 * Connects via TLS-encrypted TCP to our HomeLink Host Steam App (:47996),
 * verifies the pinned SHA-256 certificate + 256-bit session token, splits NAL units with
 * zero per-frame allocations, and decodes directly to a SurfaceView Surface via Android MediaCodec.
 */
class HardwareH264StreamClient {

    private companion object {
        const val READ_TIMEOUT_MS = 500
        const val MAX_INPUT_WAITS = 12 // ~100 ms worst case before giving up on one frame
        const val NO_PICTURE_TIMEOUT_MS = 8000L
        const val UDP_POLL_MS = 5
    }

    fun streamToSurface(
        hostIp: String,
        h264Port: Int,
        width: Int = 1920,
        height: Int = 1080,
        fps: Int = 60,
        bitrateMbps: Int = 25,
        sessionToken: String,
        useTls: Boolean,
        expectedCertSha256: String?,
        surface: Surface,
        preferUdp: Boolean = true
    ): Flow<H264StreamTelemetry> = flow {
        emit(H264StreamTelemetry.Connecting)

        var socket: Socket? = null
        // UDP video (with error repair) when the host supports it: lost Wi-Fi packets don't stall it like TCP
        val udpSocket: java.net.DatagramSocket? = if (preferUdp) {
            runCatching {
                java.net.DatagramSocket(0).apply {
                    receiveBufferSize = 4 shl 20
                    soTimeout = UDP_POLL_MS
                }
            }.getOrNull()
        } else {
            null
        }
        var codec: MediaCodec? = null

        try {
            val cleanIp = hostIp.trim()
            val activeSocket: Socket = if (useTls) {
                val factory = HomeLinkCrypto.createPinnedSslSocketFactory(expectedSha256Hex = expectedCertSha256)
                (factory.createSocket() as SSLSocket).apply {
                    tcpNoDelay = true
                    receiveBufferSize = 256 * 1024
                    connect(InetSocketAddress(cleanIp, h264Port), 4000)
                    startHandshake()
                }
            } else {
                Socket().apply {
                    tcpNoDelay = true
                    receiveBufferSize = 256 * 1024
                    connect(InetSocketAddress(cleanIp, h264Port), 4000)
                }
            }
            socket = activeSocket
            // Short read timeout so a stalled host can't block cancellation (stop / surface destroyed)
            activeSocket.soTimeout = READ_TIMEOUT_MS

            // Send authenticated 1080p stream negotiation header line to HomeLink Host
            val handshake = JSONObject()
                .put("w", width)
                .put("h", height)
                .put("fps", fps)
                .put("mbps", bitrateMbps)
                .put("token", sessionToken)
                .apply { udpSocket?.let { put("transport", "udp").put("udp_port", it.localPort) } }
                .toString() + "\n"
            activeSocket.getOutputStream().write(handshake.toByteArray(Charsets.UTF_8))
            activeSocket.getOutputStream().flush()

            // The decoder is created once SPS + PPS arrive and gets them as csd-0 / csd-1, then is fed
            // whole frames (access units) starting at the first keyframe. Feeding loose NAL units
            // before the decoder has its config makes some Chromebook decoders fail or stall.
            var activeCodec: MediaCodec? = null

            val input = activeSocket.getInputStream()
            val readBuf = ByteArray(65536)
            val parser = AnnexBNalParser(initialCapacityBytes = 512 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()

            var framesInWindow = 0
            var bytesInWindow = 0L
            var totalBytes = 0L
            var totalFramesDecoded = 0L
            val streamStartMs = System.currentTimeMillis()
            var windowStartMs = streamStartMs
            var presentationUs = 0L
            val frameStepUs = (1_000_000L / fps.coerceIn(15, 60))

            // presentation time -> time the frame arrived, to measure on-device decode delay
            val arrivalByPts = HashMap<Long, Long>()
            var latencySumMs = 0L
            var latencyCount = 0

            fun drainOutput(c: MediaCodec) {
                var outIndex = c.dequeueOutputBuffer(bufferInfo, 0L)
                while (outIndex >= 0 || outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outIndex >= 0) {
                        arrivalByPts.remove(bufferInfo.presentationTimeUs)?.let {
                            latencySumMs += System.currentTimeMillis() - it
                            latencyCount++
                        }
                        // Show every frame the moment it is decoded: no render scheduling or extra buffering
                        c.releaseOutputBuffer(outIndex, true)
                        framesInWindow++
                        totalFramesDecoded++
                    }
                    outIndex = c.dequeueOutputBuffer(bufferInfo, 0L)
                }
            }

            fun createDecoder(spsBytes: ByteArray, ppsBytes: ByteArray): MediaCodec {
                fun format(lowLatency: Boolean) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024)
                    setByteBuffer("csd-0", ByteBuffer.wrap(spsBytes))
                    setByteBuffer("csd-1", ByteBuffer.wrap(ppsBytes))
                    // HomeLink Host encodes BT.709 limited range; say so in case the decoder ignores the stream's tags
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                    if (lowLatency) {
                        setInteger(MediaFormat.KEY_PRIORITY, 0) // realtime
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                        }
                    }
                }
                val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                try {
                    c.configure(format(lowLatency = true), surface, null, 0)
                } catch (_: Exception) {
                    // Some decoders refuse the low-latency hint; plain configuration still works
                    c.reset()
                    c.configure(format(lowLatency = false), surface, null, 0)
                }
                c.start()
                return c
            }

            fun queueFrame(c: MediaCodec, bytes: ByteArray, flags: Int) {
                // Wait (while draining decoded frames) for a free input buffer instead of dropping
                // the frame: a dropped keyframe corrupts video until the next one.
                var inputIndex = c.dequeueInputBuffer(8000L)
                var waits = 0
                while (inputIndex < 0 && waits < MAX_INPUT_WAITS) {
                    drainOutput(c)
                    inputIndex = c.dequeueInputBuffer(8000L)
                    waits++
                }
                if (inputIndex >= 0) {
                    val dst = c.getInputBuffer(inputIndex)
                    if (dst != null && dst.capacity() >= bytes.size) {
                        dst.clear()
                        dst.put(bytes)
                        if (arrivalByPts.size > 120) arrivalByPts.clear() // decoder dropped frames; don't grow
                        arrivalByPts[presentationUs] = System.currentTimeMillis()
                        c.queueInputBuffer(inputIndex, 0, bytes.size, presentationUs, flags)
                        presentationUs += frameStepUs
                    } else {
                        c.queueInputBuffer(inputIndex, 0, 0, presentationUs, 0)
                    }
                }
                drainOutput(c)
            }

            val assembler = H264FrameAssembler(
                onConfig = { spsBytes, ppsBytes ->
                    activeCodec = createDecoder(spsBytes, ppsBytes)
                    codec = activeCodec
                },
                onFrame = { bytes, isKey ->
                    activeCodec?.let { queueFrame(it, bytes, if (isKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) }
                }
            )

            // A host that speaks UDP answers with one JSON line; an older host just starts sending
            // H.264 over this connection. Look at the first byte to tell which.
            var firstByte = -1
            while (currentCoroutineContext().isActive && firstByte < 0) {
                try {
                    firstByte = input.read()
                    if (firstByte < 0) break
                } catch (_: SocketTimeoutException) {
                    if (System.currentTimeMillis() - streamStartMs > NO_PICTURE_TIMEOUT_MS) break
                }
            }
            if (udpSocket != null && firstByte == '{'.code) {
                val line = StringBuilder("{")
                while (line.length < 4096) {
                    val b = try { input.read() } catch (_: SocketTimeoutException) { continue }
                    if (b == -1 || b == '\n'.code) break
                    line.append(b.toChar())
                }
                val reply = JSONObject(line.toString())
                val videoKey = HomeLinkCrypto.hexToBytes(reply.getString("key"))
                val receiver = UdpVideoReceiver(videoKey)
                val hostVideoPort = reply.optInt("port", 0)
                var helloCount = 0L
                var lastHelloMs = 0L
                val depacketizer = RtpH264Depacketizer(
                    onNal = { data, len -> assembler.onNalUnit(data, len) },
                    onFrameEnd = { assembler.endFrame() } // marker bit: decode now, don't wait for the next frame
                )
                val hostClosed = java.util.concurrent.atomic.AtomicBoolean(false)
                Thread {
                    // The TLS connection stays open as the control channel; the host closing it ends the stream
                    try {
                        while (true) {
                            val b = try { input.read() } catch (_: SocketTimeoutException) { continue }
                            if (b == -1) break
                        }
                    } catch (_: Exception) {
                    }
                    hostClosed.set(true)
                }.apply { isDaemon = true; name = "homelink-video-control" }.start()
                val out = activeSocket.getOutputStream()
                val packet = java.net.DatagramPacket(ByteArray(2048), 2048)
                var lostAtLastReport = 0L
                var receivedAtLastReport = 0L
                while (currentCoroutineContext().isActive && !hostClosed.get()) {
                    val now = System.currentTimeMillis()
                    // Hello every 200 ms until video flows, then each second to keep the NAT path open
                    if (hostVideoPort in 1..65535 && now - lastHelloMs >= (if (receiver.received == 0L) 200L else 1000L)) {
                        lastHelloMs = now
                        runCatching {
                            val hello = UdpVideoReceiver.helloPacket(videoKey, helloCount++)
                            udpSocket.send(java.net.DatagramPacket(hello, hello.size, activeSocket.inetAddress, hostVideoPort))
                        }
                    }
                    try {
                        udpSocket.receive(packet)
                        bytesInWindow += packet.length
                        totalBytes += packet.length
                        receiver.onDatagram(packet.data, packet.length, System.currentTimeMillis()).forEach(depacketizer::feed)
                    } catch (_: SocketTimeoutException) {
                        receiver.poll(System.currentTimeMillis()).forEach(depacketizer::feed)
                    }
                    activeCodec?.let { drainOutput(it) }

                    if (totalFramesDecoded == 0L && now - streamStartMs > NO_PICTURE_TIMEOUT_MS) {
                        emit(
                            H264StreamTelemetry.Error(
                                if (totalBytes == 0L) {
                                    "Connected, but no video packets arrived over UDP. A firewall on this device or network may block them."
                                } else {
                                    "Received ${totalBytes / 1024} KB of video over UDP but no picture yet."
                                }
                            )
                        )
                        return@flow
                    }
                    val elapsed = now - windowStartMs
                    if (elapsed >= 1000L) {
                        val lostNow = receiver.lost - lostAtLastReport
                        val receivedNow = receiver.received - receivedAtLastReport
                        lostAtLastReport = receiver.lost
                        receivedAtLastReport = receiver.received
                        // Loss report: the host lowers the bitrate when Wi-Fi keeps dropping packets
                        runCatching {
                            out.write("{\"lost\":$lostNow,\"recv\":$receivedNow}\n".toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                        if (totalFramesDecoded > 0L) {
                            val liveFps = ((framesInWindow * 1000L) / elapsed).toInt()
                            val mbps = (bytesInWindow * 8.0) / (elapsed * 1000.0)
                            val decodeMs = if (latencyCount > 0) (latencySumMs / latencyCount).toInt() else 0
                            val lossPct = if (lostNow + receivedNow > 0) 100.0 * lostNow / (lostNow + receivedNow) else 0.0
                            emit(
                                H264StreamTelemetry.Live(
                                    liveFps, mbps, width, height, isEncrypted = true,
                                    decodeLatencyMs = decodeMs, lossPercent = lossPct, isUdp = true
                                )
                            )
                        }
                        latencySumMs = 0L
                        latencyCount = 0
                        framesInWindow = 0
                        bytesInWindow = 0L
                        windowStartMs = now
                    }
                }
                if (hostClosed.get() && currentCoroutineContext().isActive) {
                    emit(H264StreamTelemetry.Error("HomeLink Host ended the video stream."))
                }
                return@flow
            }
            if (firstByte >= 0) {
                totalBytes++
                parser.feed(byteArrayOf(firstByte.toByte()), 1) { data, len, _ -> assembler.onNalUnit(data, len) }
            }

            while (currentCoroutineContext().isActive) {
                val n = try {
                    input.read(readBuf)
                } catch (_: SocketTimeoutException) {
                    -2 // no data yet; fall through to re-check cancellation and the watchdog
                }
                if (n == -1) {
                    // The host closes the socket without sending video when it rejects the session
                    // token (e.g. HomeLink Host was restarted, so earlier pairings are gone) or when
                    // its encoder fails. Say so instead of leaving the screen on "Connecting".
                    emit(
                        H264StreamTelemetry.Error(
                            if (totalBytes == 0L) {
                                "HomeLink Host closed the stream before sending video. If HomeLink Host was restarted, pair again with the PIN it shows now. Otherwise check ~/.local/share/homelink-host/ffmpeg.log on the Steam Machine."
                            } else {
                                "HomeLink Host ended the video stream."
                            }
                        )
                    )
                    break
                }
                if (n > 0) {
                    bytesInWindow += n
                    totalBytes += n
                    parser.feed(readBuf, n) { data, len, _ -> assembler.onNalUnit(data, len) }
                }

                val now = System.currentTimeMillis()
                if (totalFramesDecoded == 0L && now - streamStartMs > NO_PICTURE_TIMEOUT_MS) {
                    val kb = totalBytes / 1024
                    emit(
                        H264StreamTelemetry.Error(
                            when {
                                totalBytes == 0L -> "Connected, but HomeLink Host sent no video for ${NO_PICTURE_TIMEOUT_MS / 1000}s. Check ~/.local/share/homelink-host/ffmpeg.log on the Steam Machine."
                                !assembler.hasConfig -> "Received $kb KB from HomeLink Host but no H.264 stream header (SPS/PPS)."
                                !assembler.hasKeyframe -> "Received $kb KB of video but no keyframe yet."
                                else -> "Received $kb KB of video but this device's decoder showed no picture."
                            }
                        )
                    )
                    break
                }
                val elapsed = now - windowStartMs
                if (elapsed >= 1000L) {
                    val liveFps = ((framesInWindow * 1000L) / elapsed).toInt()
                    val mbps = (bytesInWindow * 8.0) / (elapsed * 1000.0)
                    if (totalFramesDecoded > 0L) {
                        val decodeMs = if (latencyCount > 0) (latencySumMs / latencyCount).toInt() else 0
                        emit(H264StreamTelemetry.Live(liveFps, mbps, width, height, isEncrypted = useTls, decodeLatencyMs = decodeMs))
                        latencySumMs = 0L
                        latencyCount = 0
                    }
                    framesInWindow = 0
                    bytesInWindow = 0L
                    windowStartMs = now
                }
            }
        } catch (e: Exception) {
            if (currentCoroutineContext().isActive) {
                emit(
                    H264StreamTelemetry.Error(
                        "Can't stream from $hostIp:$h264Port: " + (e.message ?: e.javaClass.simpleName)
                    )
                )
            }
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            try {
                udpSocket?.close()
            } catch (_: Exception) {
            }
        }
    }.flowOn(Dispatchers.IO)
}
