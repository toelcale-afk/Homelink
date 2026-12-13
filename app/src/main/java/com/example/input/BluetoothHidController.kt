package com.example.input

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

data class PairedBtHost(
    val name: String,
    val address: String
)

sealed class BluetoothHidUiState {
    data object Idle : BluetoothHidUiState()
    data class Unsupported(val reason: String) : BluetoothHidUiState()
    data object Registering : BluetoothHidUiState()
    data class Ready(val pairedDevices: List<PairedBtHost>) : BluetoothHidUiState()
    data class Connecting(val targetName: String) : BluetoothHidUiState()
    data class Connected(val hostName: String, val hostAddress: String) : BluetoothHidUiState()
    data class Error(val message: String) : BluetoothHidUiState()
}

/**
 * Turns the Chromebook / Android device into a real Bluetooth HID Keyboard + Mouse
 * using Android's BluetoothHidDevice profile (API 28+).
 * Lets you keep GENKI ShadowCast for zero-Wi-Fi HDMI video while using your
 * Chromebook's built-in keyboard and trackpad directly on the Steam Machine.
 */
class BluetoothHidController(private val context: Context) {

    companion object {
        private const val REPORT_ID_KEYBOARD: Int = 1
        private const val REPORT_ID_MOUSE: Int = 2

        // Combined HID Report Descriptor: Report 1 = Boot Keyboard (8 bytes), Report 2 = Relative Mouse (4 bytes)
        private val HID_DESCRIPTOR = byteArrayOf(
            // === Keyboard (Report ID 1) ===
            0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
            0x09.toByte(), 0x06.toByte(), // Usage (Keyboard)
            0xA1.toByte(), 0x01.toByte(), // Collection (Application)
            0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (1)
            0x05.toByte(), 0x07.toByte(), // Usage Page (Key Codes)
            0x19.toByte(), 0xE0.toByte(), // Usage Minimum (224)
            0x29.toByte(), 0xE7.toByte(), // Usage Maximum (231)
            0x15.toByte(), 0x00.toByte(), // Logical Minimum (0)
            0x25.toByte(), 0x01.toByte(), // Logical Maximum (1)
            0x75.toByte(), 0x01.toByte(), // Report Size (1)
            0x95.toByte(), 0x08.toByte(), // Report Count (8)
            0x81.toByte(), 0x02.toByte(), // Input (Data, Variable, Absolute) - Modifier byte
            0x95.toByte(), 0x01.toByte(), // Report Count (1)
            0x75.toByte(), 0x08.toByte(), // Report Size (8)
            0x81.toByte(), 0x01.toByte(), // Input (Constant) - Reserved byte
            0x95.toByte(), 0x06.toByte(), // Report Count (6)
            0x75.toByte(), 0x08.toByte(), // Report Size (8)
            0x15.toByte(), 0x00.toByte(), // Logical Minimum (0)
            0x25.toByte(), 0x65.toByte(), // Logical Maximum (101)
            0x05.toByte(), 0x07.toByte(), // Usage Page (Key Codes)
            0x19.toByte(), 0x00.toByte(), // Usage Minimum (0)
            0x29.toByte(), 0x65.toByte(), // Usage Maximum (101)
            0x81.toByte(), 0x00.toByte(), // Input (Data, Array) - 6 Key Rollover
            0xC0.toByte(),                // End Collection

            // === Mouse (Report ID 2) ===
            0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
            0x09.toByte(), 0x02.toByte(), // Usage (Mouse)
            0xA1.toByte(), 0x01.toByte(), // Collection (Application)
            0x85.toByte(), REPORT_ID_MOUSE.toByte(), // Report ID (2)
            0x09.toByte(), 0x01.toByte(), // Usage (Pointer)
            0xA1.toByte(), 0x00.toByte(), // Collection (Physical)
            0x05.toByte(), 0x09.toByte(), // Usage Page (Buttons)
            0x19.toByte(), 0x01.toByte(), // Usage Minimum (1)
            0x29.toByte(), 0x03.toByte(), // Usage Maximum (3)
            0x15.toByte(), 0x00.toByte(), // Logical Minimum (0)
            0x25.toByte(), 0x01.toByte(), // Logical Maximum (1)
            0x95.toByte(), 0x03.toByte(), // Report Count (3)
            0x75.toByte(), 0x01.toByte(), // Report Size (1)
            0x81.toByte(), 0x02.toByte(), // Input (Data, Variable, Absolute)
            0x95.toByte(), 0x01.toByte(), // Report Count (1)
            0x75.toByte(), 0x05.toByte(), // Report Size (5)
            0x81.toByte(), 0x01.toByte(), // Input (Constant) - Padding
            0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
            0x09.toByte(), 0x30.toByte(), // Usage (X)
            0x09.toByte(), 0x31.toByte(), // Usage (Y)
            0x09.toByte(), 0x38.toByte(), // Usage (Wheel)
            0x15.toByte(), 0x81.toByte(), // Logical Minimum (-127)
            0x25.toByte(), 0x7F.toByte(), // Logical Maximum (127)
            0x75.toByte(), 0x08.toByte(), // Report Size (8)
            0x95.toByte(), 0x03.toByte(), // Report Count (3)
            0x81.toByte(), 0x06.toByte(), // Input (Data, Variable, Relative)
            0xC0.toByte(),                // End Collection (Physical)
            0xC0.toByte()                 // End Collection (Application)
        )
    }

    private val _state = MutableStateFlow<BluetoothHidUiState>(BluetoothHidUiState.Idle)
    val state: StateFlow<BluetoothHidUiState> = _state.asStateFlow()

    private val executor = Executors.newSingleThreadExecutor()
    private var hidDevice: BluetoothHidDevice? = null
    private var connectedHost: BluetoothDevice? = null
    private var modifierMask: Int = 0
    private val activeKeys = LinkedHashSet<Byte>()
    private var mouseButtonsMask: Int = 0

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @SuppressLint("MissingPermission")
    fun activate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            _state.value = BluetoothHidUiState.Unsupported(
                "Bluetooth HID Keyboard & Mouse requires Android 9+ (ChromeOS ARCVM). Use Direct Cable UDP mode instead."
            )
            return
        }

        val adapter = bluetoothAdapter
        if (adapter == null) {
            _state.value = BluetoothHidUiState.Unsupported(
                "Bluetooth hardware is unavailable in this environment. Use Direct Cable UDP mode instead."
            )
            return
        }
        if (!adapter.isEnabled) {
            _state.value = BluetoothHidUiState.Error(
                "Bluetooth is turned off. Enable Bluetooth on your Chromebook and tap Activate again."
            )
            return
        }

        _state.value = BluetoothHidUiState.Registering

        try {
            val bound = adapter.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
            if (!bound) {
                _state.value = BluetoothHidUiState.Unsupported(
                    "This device does not expose the Bluetooth HID Device profile. Use Direct Ethernet/USB-C Cable mode instead."
                )
            }
        } catch (e: SecurityException) {
            _state.value = BluetoothHidUiState.Error("Bluetooth permission denied. Grant permission to enable HID control.")
        } catch (e: Exception) {
            _state.value = BluetoothHidUiState.Error(e.message ?: "Unable to initialize Bluetooth HID profile.")
        }
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return

            val deviceProxy = proxy as? BluetoothHidDevice ?: return
            hidDevice = deviceProxy

            val sdp = BluetoothHidDeviceAppSdpSettings(
                "HomeLink Chromebook KVM",
                "Chromebook Keyboard & Trackpad for Steam Machine",
                "HomeLink",
                BluetoothHidDevice.SUBCLASS1_COMBO,
                HID_DESCRIPTOR
            )

            try {
                deviceProxy.registerApp(sdp, null, null, executor, hidCallback)
            } catch (e: Exception) {
                _state.value = BluetoothHidUiState.Error(e.message ?: "Failed to register HID keyboard/mouse profile.")
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = null
                connectedHost = null
                _state.value = BluetoothHidUiState.Idle
            }
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            if (registered) {
                _state.value = BluetoothHidUiState.Ready(loadPairedDevices())
            } else {
                connectedHost = null
                _state.value = BluetoothHidUiState.Idle
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedHost = device
                    val name = device?.name?.ifBlank { device.address } ?: "Steam Machine"
                    _state.value = BluetoothHidUiState.Connected(name, device?.address ?: "")
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    val name = device?.name?.ifBlank { device.address } ?: "Steam Machine"
                    _state.value = BluetoothHidUiState.Connecting(name)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectedHost = null
                    _state.value = BluetoothHidUiState.Ready(loadPairedDevices())
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun loadPairedDevices(): List<PairedBtHost> {
        return try {
            bluetoothAdapter?.bondedDevices
                ?.map { PairedBtHost(name = it.name?.ifBlank { it.address } ?: it.address, address = it.address) }
                ?.sortedBy { it.name.lowercase() }
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToHost(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val device = try {
            bluetoothAdapter?.getRemoteDevice(address)
        } catch (_: Exception) {
            null
        } ?: return
        try {
            _state.value = BluetoothHidUiState.Connecting(device.name ?: address)
            hidDevice?.connect(device)
        } catch (e: Exception) {
            _state.value = BluetoothHidUiState.Error(e.message ?: "Failed to connect over Bluetooth HID.")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectHost() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val host = connectedHost ?: return
        try {
            hidDevice?.disconnect(host)
        } catch (_: Exception) {
        }
        connectedHost = null
        _state.value = BluetoothHidUiState.Ready(loadPairedDevices())
    }

    @SuppressLint("MissingPermission")
    fun sendKey(nativeKeyCode: Int, pressed: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val host = connectedHost ?: return
        val proxy = hidDevice ?: return

        val modBit = HidKeyMapper.modifierMaskForKey(nativeKeyCode)
        if (modBit != 0) {
            modifierMask = if (pressed) modifierMask or modBit else modifierMask and modBit.inv()
            transmitKeyboardReport(proxy, host)
            return
        }

        val usage = HidKeyMapper.toHidUsageId(nativeKeyCode) ?: return
        if (pressed) {
            if (activeKeys.size < 6) activeKeys.add(usage)
        } else {
            activeKeys.remove(usage)
        }
        transmitKeyboardReport(proxy, host)
    }

    @SuppressLint("MissingPermission")
    fun sendKeyTap(usageId: Byte, modifiers: Int = 0) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val host = connectedHost ?: return
        val proxy = hidDevice ?: return
        val downReport = byteArrayOf(modifiers.toByte(), 0, usageId, 0, 0, 0, 0, 0)
        val upReport = ByteArray(8)
        try {
            proxy.sendReport(host, REPORT_ID_KEYBOARD, downReport)
            proxy.sendReport(host, REPORT_ID_KEYBOARD, upReport)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun transmitKeyboardReport(proxy: BluetoothHidDevice, host: BluetoothDevice) {
        val report = ByteArray(8)
        report[0] = modifierMask.toByte()
        report[1] = 0
        var idx = 2
        for (key in activeKeys) {
            if (idx >= 8) break
            report[idx++] = key
        }
        try {
            proxy.sendReport(host, REPORT_ID_KEYBOARD, report)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun sendRelativeMouse(dx: Int, dy: Int, wheel: Int = 0) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val host = connectedHost ?: return
        val proxy = hidDevice ?: return
        val report = byteArrayOf(
            mouseButtonsMask.toByte(),
            dx.coerceIn(-127, 127).toByte(),
            dy.coerceIn(-127, 127).toByte(),
            wheel.coerceIn(-127, 127).toByte()
        )
        try {
            proxy.sendReport(host, REPORT_ID_MOUSE, report)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun setMouseButton(buttonBit: Int, pressed: Boolean) {
        mouseButtonsMask = if (pressed) mouseButtonsMask or buttonBit else mouseButtonsMask and buttonBit.inv()
        sendRelativeMouse(0, 0, 0)
    }

    @SuppressLint("MissingPermission")
    fun release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                connectedHost?.let { hidDevice?.disconnect(it) }
                hidDevice?.unregisterApp()
                hidDevice?.let { bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
            } catch (_: Exception) {
            }
        }
        hidDevice = null
        connectedHost = null
        activeKeys.clear()
        modifierMask = 0
        mouseButtonsMask = 0
    }
}
