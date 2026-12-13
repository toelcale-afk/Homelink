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
        val isEncrypted: Boolean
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
 * Hardware-accelerated 1080p60 H.264 (AVC) low-latency stream receiver (Moonlight-style).
 * Connects via TLS-encrypted TCP to our HomeLink Host Steam App (:47996),
 * verifies the pinned SHA-256 certificate + 256-bit session token, splits NAL units with
 * zero per-frame allocations, and decodes directly to a SurfaceView Surface via Android MediaCodec.
 */
class HardwareH264StreamClient {

    private companion object {
        const val READ_TIMEOUT_MS = 500
        const val MAX_INPUT_WAITS = 12 // ~100 ms worst case before giving up on one NAL unit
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
        surface: Surface
    ): Flow<H264StreamTelemetry> = flow {
        emit(H264StreamTelemetry.Connecting)

        var socket: Socket? = null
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
                .toString() + "\n"
            activeSocket.getOutputStream().write(handshake.toByteArray(Charsets.UTF_8))
            activeSocket.getOutputStream().flush()

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 512 * 1024)
                setInteger(MediaFormat.KEY_PRIORITY, 0) // Realtime decoding priority
                setInteger(MediaFormat.KEY_OPERATING_RATE, fps.coerceAtLeast(60))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
            }
            val activeCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(format, surface, null, 0)
                start()
            }
            codec = activeCodec

            val input = activeSocket.getInputStream()
            val readBuf = ByteArray(65536)
            val parser = AnnexBNalParser(initialCapacityBytes = 512 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()

            var framesInWindow = 0
            var bytesInWindow = 0L
            var totalBytes = 0L
            var windowStartMs = System.currentTimeMillis()
            var presentationUs = 0L
            val frameStepUs = (1_000_000L / fps.coerceIn(15, 60))

            fun drainOutput() {
                var outIndex = activeCodec.dequeueOutputBuffer(bufferInfo, 0L)
                while (outIndex >= 0 || outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outIndex >= 0) {
                        activeCodec.releaseOutputBuffer(outIndex, true)
                        framesInWindow++
                    }
                    outIndex = activeCodec.dequeueOutputBuffer(bufferInfo, 0L)
                }
            }

            fun submitNalUnit(nalData: ByteArray, nalLen: Int, isCodecConfig: Boolean) {
                // Wait (while draining decoded frames) for a free input buffer instead of silently
                // dropping the NAL unit: a dropped SPS/PPS or keyframe corrupts video until the next one.
                var inputIndex = activeCodec.dequeueInputBuffer(8000L)
                var waits = 0
                while (inputIndex < 0 && waits < MAX_INPUT_WAITS) {
                    drainOutput()
                    inputIndex = activeCodec.dequeueInputBuffer(8000L)
                    waits++
                }
                if (inputIndex >= 0) {
                    val dst = activeCodec.getInputBuffer(inputIndex)
                    if (dst != null && dst.capacity() >= nalLen) {
                        dst.clear()
                        dst.put(nalData, 0, nalLen)
                        val flags = if (isCodecConfig) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
                        activeCodec.queueInputBuffer(inputIndex, 0, nalLen, presentationUs, flags)
                        if (!isCodecConfig) {
                            presentationUs += frameStepUs
                        }
                    } else {
                        activeCodec.queueInputBuffer(inputIndex, 0, 0, presentationUs, 0)
                    }
                }
                drainOutput()
            }

            while (currentCoroutineContext().isActive) {
                val n = try {
                    input.read(readBuf)
                } catch (_: SocketTimeoutException) {
                    continue // no data yet; loop to re-check cancellation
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
                bytesInWindow += n
                totalBytes += n

                parser.feed(readBuf, n, ::submitNalUnit)

                val now = System.currentTimeMillis()
                val elapsed = now - windowStartMs
                if (elapsed >= 1000L) {
                    val liveFps = ((framesInWindow * 1000L) / elapsed).toInt()
                    val mbps = (bytesInWindow * 8.0) / (elapsed * 1000.0)
                    emit(H264StreamTelemetry.Live(liveFps, mbps, width, height, isEncrypted = useTls))
                    framesInWindow = 0
                    bytesInWindow = 0L
                    windowStartMs = now
                }
            }
        } catch (e: Exception) {
            if (currentCoroutineContext().isActive) {
                emit(
                    H264StreamTelemetry.Error(
                        e.message ?: "Unable to connect to HomeLink Host H.264 stream at $hostIp:$h264Port."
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
        }
    }.flowOn(Dispatchers.IO)
}
