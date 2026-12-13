package com.example.input

import android.view.KeyEvent
import com.example.data.model.InputTransportMode
import com.example.network.UdpInputForwarder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Unified input dispatcher routing Chromebook keyboard, trackpad/mouse, pointer-capture,
 * and virtual gamepad events to either Bluetooth HID (primary) or Direct Cable UDP (fallback).
 */
class DirectInputRouter(
    val bluetoothHidController: BluetoothHidController,
    val udpInputForwarder: UdpInputForwarder
) {
    private val _activeTransport = MutableStateFlow(InputTransportMode.BLUETOOTH_HID)
    val activeTransport: StateFlow<InputTransportMode> = _activeTransport.asStateFlow()

    private val _cableConnectedEndpoint = MutableStateFlow<String?>(null)
    val cableConnectedEndpoint: StateFlow<String?> = _cableConnectedEndpoint.asStateFlow()

    private val _lastTelemetry = MutableStateFlow("Ready for keyboard & trackpad input")
    val lastTelemetry: StateFlow<String> = _lastTelemetry.asStateFlow()

    @Volatile
    var mouseSensitivity: Float = 1.6f

    @Volatile
    var scrollSpeed: Int = 3

    fun setTransport(mode: InputTransportMode) {
        _activeTransport.value = mode
    }

    fun connectDirectCable(ip: String, port: Int, udpKeyHex: String? = null) {
        val cleanIp = ip.trim()
        if (cleanIp.isBlank()) return
        udpInputForwarder.start(cleanIp, port, udpKeyHex)
        _cableConnectedEndpoint.value = "$cleanIp:$port"
        _activeTransport.value = InputTransportMode.DIRECT_CABLE_UDP
        _lastTelemetry.value = if (!udpKeyHex.isNullOrBlank()) {
            "Encrypted UDP linked -> $cleanIp:$port"
        } else {
            "Cable UDP linked -> $cleanIp:$port"
        }
    }

    fun disconnectDirectCable() {
        udpInputForwarder.stop()
        _cableConnectedEndpoint.value = null
        _lastTelemetry.value = "Direct cable disconnected"
    }

    fun isAnyLinkActive(): Boolean {
        return when (_activeTransport.value) {
            InputTransportMode.BLUETOOTH_HID ->
                bluetoothHidController.state.value is BluetoothHidUiState.Connected
            InputTransportMode.DIRECT_CABLE_UDP ->
                _cableConnectedEndpoint.value != null
        }
    }

    fun sendKey(nativeKeyCode: Int, pressed: Boolean): Boolean {
        val isSupported = HidKeyMapper.modifierMaskForKey(nativeKeyCode) != 0 ||
            HidKeyMapper.toHidUsageId(nativeKeyCode) != null ||
            HidKeyMapper.toXdotoolKeyName(nativeKeyCode) != null
        if (!isSupported) return false

        val label = HidKeyMapper.readableLabel(nativeKeyCode)
        when (_activeTransport.value) {
            InputTransportMode.BLUETOOTH_HID -> {
                bluetoothHidController.sendKey(nativeKeyCode, pressed)
                if (pressed) _lastTelemetry.value = "BT HID • Key $label"
            }
            InputTransportMode.DIRECT_CABLE_UDP -> {
                val xdo = HidKeyMapper.toXdotoolKeyName(nativeKeyCode)
                if (xdo != null && udpInputForwarder.isActive) {
                    udpInputForwarder.sendKey(xdo, pressed)
                    if (pressed) _lastTelemetry.value = "Cable • Key $label"
                }
            }
        }
        return true
    }

    fun sendQuickShortcut(label: String, hidUsage: Byte, modifiers: Int, xdoName: String) {
        when (_activeTransport.value) {
            InputTransportMode.BLUETOOTH_HID -> {
                bluetoothHidController.sendKeyTap(hidUsage, modifiers)
                _lastTelemetry.value = "BT HID • $label"
            }
            InputTransportMode.DIRECT_CABLE_UDP -> {
                if (udpInputForwarder.isActive) {
                    udpInputForwarder.sendKeyTap(xdoName)
                    _lastTelemetry.value = "Cable • $label"
                }
            }
        }
    }

    fun sendVirtualGamepadButton(button: String, pressed: Boolean) {
        val mappedKeyCode = when (button.uppercase()) {
            "UP" -> KeyEvent.KEYCODE_DPAD_UP
            "DOWN" -> KeyEvent.KEYCODE_DPAD_DOWN
            "LEFT" -> KeyEvent.KEYCODE_DPAD_LEFT
            "RIGHT" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "A" -> KeyEvent.KEYCODE_ENTER
            "B" -> KeyEvent.KEYCODE_ESCAPE
            "X" -> KeyEvent.KEYCODE_SPACE
            "Y" -> KeyEvent.KEYCODE_TAB
            "START" -> KeyEvent.KEYCODE_ESCAPE
            "SELECT" -> KeyEvent.KEYCODE_TAB
            else -> null
        }
        if (_activeTransport.value == InputTransportMode.BLUETOOTH_HID) {
            if (mappedKeyCode != null) {
                bluetoothHidController.sendKey(mappedKeyCode, pressed)
                if (pressed) _lastTelemetry.value = "BT HID • Pad $button"
            }
        } else {
            if (udpInputForwarder.isActive) {
                udpInputForwarder.sendGamepadButton(button, pressed)
                if (pressed) _lastTelemetry.value = "Cable • Pad $button"
            }
        }
    }

    fun sendRelativeMouse(rawDx: Float, rawDy: Float) {
        val dx = (rawDx * mouseSensitivity).roundToInt().coerceIn(-127, 127)
        val dy = (rawDy * mouseSensitivity).roundToInt().coerceIn(-127, 127)
        if (dx == 0 && dy == 0) return
        when (_activeTransport.value) {
            InputTransportMode.BLUETOOTH_HID -> {
                bluetoothHidController.sendRelativeMouse(dx, dy, 0)
            }
            InputTransportMode.DIRECT_CABLE_UDP -> {
                if (udpInputForwarder.isActive) {
                    udpInputForwarder.sendMouseRelative(dx, dy)
                }
            }
        }
    }

    /**
     * buttonIndex: 1 = Left, 2 = Middle, 3 = Right
     */
    fun sendMouseButton(buttonIndex: Int, pressed: Boolean) {
        val label = when (buttonIndex) {
            3 -> "Right Click"
            2 -> "Middle Click"
            else -> "Left Click"
        }
        when (_activeTransport.value) {
            InputTransportMode.BLUETOOTH_HID -> {
                val hidBit = when (buttonIndex) {
                    3 -> 0x02
                    2 -> 0x04
                    else -> 0x01
                }
                bluetoothHidController.setMouseButton(hidBit, pressed)
                if (pressed) _lastTelemetry.value = "BT HID • $label"
            }
            InputTransportMode.DIRECT_CABLE_UDP -> {
                if (udpInputForwarder.isActive) {
                    udpInputForwarder.sendMouseButton(buttonIndex, pressed)
                    if (pressed) _lastTelemetry.value = "Cable • $label"
                }
            }
        }
    }

    fun sendMouseClick(buttonIndex: Int) {
        sendMouseButton(buttonIndex, true)
        sendMouseButton(buttonIndex, false)
    }

    fun sendScroll(directionSign: Int) {
        val delta = (directionSign * scrollSpeed).coerceIn(-12, 12)
        if (delta == 0) return
        val dirLabel = if (delta > 0) "Scroll Up" else "Scroll Down"
        when (_activeTransport.value) {
            InputTransportMode.BLUETOOTH_HID -> {
                bluetoothHidController.sendRelativeMouse(0, 0, delta)
                _lastTelemetry.value = "BT HID • $dirLabel"
            }
            InputTransportMode.DIRECT_CABLE_UDP -> {
                if (udpInputForwarder.isActive) {
                    udpInputForwarder.sendMouseScroll(delta)
                    _lastTelemetry.value = "Cable • $dirLabel"
                }
            }
        }
    }

    fun release() {
        bluetoothHidController.release()
        udpInputForwarder.stop()
        _cableConnectedEndpoint.value = null
    }
}
