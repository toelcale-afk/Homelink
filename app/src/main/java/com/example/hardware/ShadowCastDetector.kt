package com.example.hardware

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DetectedCaptureDevice(
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val isKnownShadowCast: Boolean,
    val detail: String
)

data class ShadowCastHardwareStatus(
    val isDetected: Boolean = false,
    val primaryDeviceName: String = "No ShadowCast detected",
    val detailLabel: String = "Plug GENKI ShadowCast HDMI into Steam Machine and USB-C into Chromebook",
    val isKnownGenkiOrCapture: Boolean = false,
    val externalCameraCount: Int = 0,
    val usbCaptureDevices: List<DetectedCaptureDevice> = emptyList(),
    val hasCameraPermission: Boolean = false
)

/**
 * Live hardware detector for GENKI ShadowCast (1 & 2) and USB-C UVC HDMI capture cards.
 * Uses zero-permission Android UsbManager enumeration + CameraManager external camera detection
 * and listens live for USB plug/unplug events so setup is instant and automatic.
 */
class ShadowCastDetector(private val context: Context) {

    companion object {
        // Known HDMI USB capture card USB Vendor IDs
        private const val VID_MACROSILICON = 0x534D // GENKI ShadowCast (MS2109) & HDMI UVC capture sticks
        private const val VID_MACROSILICON_2 = 0x345F // GENKI ShadowCast 2 / MS2130 USB 3.0 capture
        private const val VID_ELGATO = 0x0FD9 // Elgato Cam Link
        private const val VID_AVERMEDIA = 0x07CA // AVerMedia capture

        private val CAPTURE_NAME_HINTS = listOf(
            "shadowcast", "genki", "hdmi", "capture", "cam link", "ms2109", "ms2130", "usb video", "uvc"
        )

        /**
         * Pure classification helper for USB devices (also used by JVM unit tests).
         */
        fun classifyUsbDevice(
            vendorId: Int,
            productId: Int,
            productName: String?,
            manufacturerName: String?,
            hasVideoInterface: Boolean
        ): DetectedCaptureDevice? {
            val combinedName = listOfNotNull(manufacturerName, productName)
                .joinToString(" ")
                .trim()
            val lower = combinedName.lowercase()

            val isKnownVid = vendorId == VID_MACROSILICON ||
                vendorId == VID_MACROSILICON_2 ||
                vendorId == VID_ELGATO ||
                vendorId == VID_AVERMEDIA
            val matchesName = CAPTURE_NAME_HINTS.any { lower.contains(it) }

            if (!hasVideoInterface && !isKnownVid && !matchesName) {
                return null
            }

            val friendlyName = when {
                lower.contains("shadowcast") || lower.contains("genki") ->
                    productName?.takeIf { it.isNotBlank() } ?: "GENKI ShadowCast"
                vendorId == VID_MACROSILICON || vendorId == VID_MACROSILICON_2 ->
                    productName?.takeIf { it.isNotBlank() } ?: "GENKI ShadowCast / HDMI Capture"
                vendorId == VID_ELGATO ->
                    productName?.takeIf { it.isNotBlank() } ?: "Elgato HDMI Capture"
                vendorId == VID_AVERMEDIA ->
                    productName?.takeIf { it.isNotBlank() } ?: "AVerMedia HDMI Capture"
                !productName.isNullOrBlank() -> productName
                else -> "USB-C HDMI Capture Card"
            }

            val vidHex = "%04X".format(vendorId)
            val pidHex = "%04X".format(productId)
            val detail = if (isKnownVid || lower.contains("shadowcast") || lower.contains("genki")) {
                "Verified USB HDMI Capture ($vidHex:$pidHex)"
            } else {
                "USB UVC Video Device ($vidHex:$pidHex)"
            }

            return DetectedCaptureDevice(
                name = friendlyName,
                vendorId = vendorId,
                productId = productId,
                isKnownShadowCast = isKnownVid || lower.contains("shadowcast") || lower.contains("genki"),
                detail = detail
            )
        }
    }

    private val _status = MutableStateFlow(ShadowCastHardwareStatus())
    val status: StateFlow<ShadowCastHardwareStatus> = _status.asStateFlow()

    private var isMonitoring = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == UsbManager.ACTION_USB_DEVICE_ATTACHED ||
                action == UsbManager.ACTION_USB_DEVICE_DETACHED
            ) {
                scanNow()
            }
        }
    }

    private val cameraAvailabilityCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) {
            scanNow()
        }

        override fun onCameraUnavailable(cameraId: String) {
            scanNow()
        }
    }

    fun startMonitoring() {
        if (isMonitoring) {
            scanNow()
            return
        }
        isMonitoring = true
        try {
            val filter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            ContextCompat.registerReceiver(
                context,
                usbReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
        }
        try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            cameraManager?.registerAvailabilityCallback(cameraAvailabilityCallback, mainHandler)
        } catch (_: Exception) {
        }
        scanNow()
    }

    fun stopMonitoring() {
        if (!isMonitoring) return
        isMonitoring = false
        try {
            context.unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
        try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            cameraManager?.unregisterAvailabilityCallback(cameraAvailabilityCallback)
        } catch (_: Exception) {
        }
    }

    fun scanNow(): ShadowCastHardwareStatus {
        val hasCameraPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        val usbDevices = inspectUsbDevices()
        val externalCamCount = countExternalCameras()

        val primaryUsb = usbDevices.firstOrNull { it.isKnownShadowCast } ?: usbDevices.firstOrNull()
        val detected = primaryUsb != null || externalCamCount > 0

        val primaryName = when {
            primaryUsb != null -> primaryUsb.name
            externalCamCount > 0 -> "USB Capture Feed ($externalCamCount detected)"
            else -> "Waiting for ShadowCast USB-C"
        }

        val detail = when {
            primaryUsb != null && externalCamCount > 0 ->
                "${primaryUsb.detail} • Video stream ready"
            primaryUsb != null ->
                "${primaryUsb.detail} • Ready to open video"
            externalCamCount > 0 ->
                "External USB UVC video feed detected on Chromebook"
            else ->
                "Plug ShadowCast HDMI into your Steam Machine and USB-C into this Chromebook"
        }

        val snapshot = ShadowCastHardwareStatus(
            isDetected = detected,
            primaryDeviceName = primaryName,
            detailLabel = detail,
            isKnownGenkiOrCapture = primaryUsb?.isKnownShadowCast == true,
            externalCameraCount = externalCamCount,
            usbCaptureDevices = usbDevices,
            hasCameraPermission = hasCameraPerm
        )
        _status.value = snapshot
        return snapshot
    }

    private fun inspectUsbDevices(): List<DetectedCaptureDevice> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        val found = mutableListOf<DetectedCaptureDevice>()
        try {
            for (device: UsbDevice in usbManager.deviceList.values) {
                var hasVideo = device.deviceClass == UsbConstants.USB_CLASS_VIDEO
                if (!hasVideo) {
                    for (i in 0 until device.interfaceCount) {
                        if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_VIDEO) {
                            hasVideo = true
                            break
                        }
                    }
                }
                val classified = classifyUsbDevice(
                    vendorId = device.vendorId,
                    productId = device.productId,
                    productName = runCatching { device.productName }.getOrNull(),
                    manufacturerName = runCatching { device.manufacturerName }.getOrNull(),
                    hasVideoInterface = hasVideo
                )
                if (classified != null) {
                    found.add(classified)
                }
            }
        } catch (_: Exception) {
        }
        return found.sortedByDescending { it.isKnownShadowCast }
    }

    private fun countExternalCameras(): Int {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return 0
        var count = 0
        try {
            for (id in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_EXTERNAL) {
                    count++
                }
            }
        } catch (_: Exception) {
        }
        return count
    }
}
