package com.example.network

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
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

sealed class AudioStreamState {
    data object Idle : AudioStreamState()
    data object Connecting : AudioStreamState()
    data class Live(val sampleRateHz: Int, val isEncrypted: Boolean) : AudioStreamState()
    data class Muted(val sampleRateHz: Int) : AudioStreamState()
    data class Unavailable(val reason: String) : AudioStreamState()
}

/**
 * Low-latency TLS-encrypted game audio receiver for HomeLink Stream.
 * Streams 48kHz 16-bit stereo PCM from Linux Host (:47994) directly into a low-latency
 * Android AudioTrack with zero codec buffering delay (~15ms).
 */
class HardwareAudioStreamClient {

    @Volatile
    var isMuted: Boolean = false

    fun streamAudio(
        hostIp: String,
        audioPort: Int,
        sessionToken: String,
        useTls: Boolean,
        expectedCertSha256: String?
    ): Flow<AudioStreamState> = flow {
        emit(AudioStreamState.Connecting)

        var socket: Socket? = null
        var audioTrack: AudioTrack? = null

        try {
            val cleanIp = hostIp.trim()
            val activeSocket: Socket = if (useTls) {
                val factory = HomeLinkCrypto.createPinnedSslSocketFactory(expectedSha256Hex = expectedCertSha256)
                (factory.createSocket() as SSLSocket).apply {
                    tcpNoDelay = true
                    receiveBufferSize = 65536
                    connect(InetSocketAddress(cleanIp, audioPort), 4000)
                    startHandshake()
                }
            } else {
                Socket().apply {
                    tcpNoDelay = true
                    receiveBufferSize = 65536
                    connect(InetSocketAddress(cleanIp, audioPort), 4000)
                }
            }
            socket = activeSocket
            // Short read timeout so a stalled host can't block cancellation
            activeSocket.soTimeout = 500

            val handshake = JSONObject()
                .put("token", sessionToken)
                .put("rate", 48000)
                .put("ch", 2)
                .toString() + "\n"
            activeSocket.getOutputStream().write(handshake.toByteArray(Charsets.UTF_8))
            activeSocket.getOutputStream().flush()

            val sampleRate = 48000
            val channelOut = AudioFormat.CHANNEL_OUT_STEREO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelOut, encoding)
                .coerceAtLeast(3840)

            val trackBuilder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(encoding)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelOut)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }

            val track = trackBuilder.build()
            audioTrack = track
            track.play()

            emit(if (isMuted) AudioStreamState.Muted(sampleRate) else AudioStreamState.Live(sampleRate, useTls))

            val input = activeSocket.getInputStream()
            val pcmBuf = ByteArray(1920) // ~10ms of 48kHz stereo 16-bit PCM
            val frameBytes = 4 // 16-bit stereo
            var carry = 0 // bytes of an incomplete sample frame kept at the start of pcmBuf
            var lastMutedState = isMuted

            while (currentCoroutineContext().isActive) {
                val read = try {
                    input.read(pcmBuf, carry, pcmBuf.size - carry)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                if (read <= 0) break
                // TCP can split anywhere; only hand whole sample frames to AudioTrack so channels
                // and byte order never drift (which sounds like loud static).
                val available = carry + read
                val n = available - (available % frameBytes)
                carry = available - n

                val mutedNow = isMuted
                if (mutedNow != lastMutedState) {
                    lastMutedState = mutedNow
                    track.setVolume(if (mutedNow) 0f else 1f)
                    emit(if (mutedNow) AudioStreamState.Muted(sampleRate) else AudioStreamState.Live(sampleRate, useTls))
                }
                if (!mutedNow && n > 0) {
                    track.write(pcmBuf, 0, n)
                }
                if (carry > 0) {
                    System.arraycopy(pcmBuf, n, pcmBuf, 0, carry)
                }
            }
        } catch (e: Exception) {
            if (currentCoroutineContext().isActive) {
                emit(AudioStreamState.Unavailable(e.message ?: "Game audio stream ended"))
            }
        } finally {
            try {
                audioTrack?.stop()
                audioTrack?.release()
            } catch (_: Exception) {
            }
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }.flowOn(Dispatchers.IO)
}
