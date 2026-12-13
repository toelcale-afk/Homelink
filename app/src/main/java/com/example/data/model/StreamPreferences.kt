package com.example.data.model

enum class InputTransportMode(val label: String, val shortLabel: String) {
    BLUETOOTH_HID("Bluetooth Keyboard & Mouse", "BT HID"),
    DIRECT_CABLE_UDP("Direct 1-Foot Cable", "Cable UDP");

    companion object {
        fun fromName(name: String?): InputTransportMode =
            entries.firstOrNull { it.name == name } ?: BLUETOOTH_HID
    }
}

data class StreamPreferences(
    val preferredTransport: InputTransportMode = InputTransportMode.BLUETOOTH_HID,
    val mouseSensitivity: Float = 1.6f,
    val scrollSpeed: Int = 3,
    val videoFillScreen: Boolean = false,
    val showHudByDefault: Boolean = true,
    val showVirtualGamepad: Boolean = false,
    val keepScreenAwake: Boolean = true,
    val lastDirectCableIp: String = "10.42.0.1",
    val lastDirectCablePort: Int = 8766
)
