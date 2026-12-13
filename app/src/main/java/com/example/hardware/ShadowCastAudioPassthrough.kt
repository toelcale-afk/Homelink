package com.example.hardware

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed class ShadowCastAudioState {
    data object Stopped : ShadowCastAudioState()
    data class Active(val deviceLabel: String, val isMuted: Boolean) : ShadowCastAudioState()
    data class Unavailable(val reason: String) : ShadowCastAudioState()
}

/**
 * Low-latency USB HDMI Audio Passthrough for GENKI ShadowCast & USB-C capture cards.
 * Captures the ShadowCast USB Audio Class (UAC) input device via AudioRecord.setPreferredDevice()
 * and plays directly to Chromebook speakers/headphones via low-latency AudioTrack.
 */
class ShadowCastAudioPassthrough(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var passthroughJob: Job? = null

    private val _state = MutableStateFlow<ShadowCastAudioState>(ShadowCastAudioState.Stopped)
    val state: StateFlow<ShadowCastAudioState> = _state.asStateFlow()

    @Volatile
    private var isMuted: Boolean = false

    @Volatile
    private var activeDeviceLabel: String = "USB HDMI Audio"

    companion object {
        private val USB_AUDIO_HINTS = listOf("shadowcast", "genki", "hdmi", "capture", "ms2109", "ms2130", "usb")

        fun findUsbCaptureAudioInput(context: Context): AudioDeviceInfo? {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
            val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val usbDevices = inputs.filter { dev ->
                dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY)
            }
            if (usbDevices.isEmpty()) return null
            return usbDevices.firstOrNull { dev ->
                val name = dev.productName?.toString()?.lowercase().orEmpty()
                USB_AUDIO_HINTS.any { name.contains(it) }
            } ?: usbDevices.firstOrNull()
        }
    }

    fun setMuted(muted: Boolean) {
        isMuted = muted
        val current = _state.value
        if (current is ShadowCastAudioState.Active) {
            _state.value = current.copy(isMuted = muted)
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        passthroughJob = scope.launch {
            var record: AudioRecord? = null
            var track: AudioTrack? = null
            try {
                val usbInput = findUsbCaptureAudioInput(context)
                if (usbInput == null) {
                    _state.value = ShadowCastAudioState.Unavailable("No ShadowCast USB audio device detected")
                    return@launch
                }

                activeDeviceLabel = usbInput.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: "ShadowCast USB Audio"

                val sampleRate = 48000
                val inMask = AudioFormat.CHANNEL_IN_STEREO
                val outMask = AudioFormat.CHANNEL_OUT_STEREO
                val encoding = AudioFormat.ENCODING_PCM_16BIT

                val minIn = AudioRecord.getMinBufferSize(sampleRate, inMask, encoding).coerceAtLeast(3840)
                val minOut = AudioTrack.getMinBufferSize(sampleRate, outMask, encoding).coerceAtLeast(3840)

                record = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.DEFAULT)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRate)
                            .setChannelMask(inMask)
                            .build()
                    )
                    .setBufferSizeInBytes(minIn * 2)
                    .build()

                record.setPreferredDevice(usbInput)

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
                            .setChannelMask(outMask)
                            .build()
                    )
                    .setBufferSizeInBytes(minOut * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                track = trackBuilder.build()

                if (record.state != AudioRecord.STATE_INITIALIZED || track.state != AudioTrack.STATE_INITIALIZED) {
                    _state.value = ShadowCastAudioState.Unavailable("USB audio stream could not initialize")
                    return@launch
                }

                record.startRecording()
                track.play()
                _state.value = ShadowCastAudioState.Active(activeDeviceLabel, isMuted)

                val buf = ByteArray(1920) // ~10ms stereo 48kHz buffer
                while (isActive) {
                    val read = record.read(buf, 0, buf.size)
                    if (read > 0 && !isMuted) {
                        track.write(buf, 0, read)
                    }
                }
            } catch (e: Exception) {
                _state.value = ShadowCastAudioState.Unavailable(e.message ?: "ShadowCast USB audio stopped")
            } finally {
                try {
                    record?.stop()
                    record?.release()
                } catch (_: Exception) {
                }
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun stop() {
        passthroughJob?.cancel()
        passthroughJob = null
        _state.value = ShadowCastAudioState.Stopped
    }
}
