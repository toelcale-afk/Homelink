package com.example.input

import android.view.KeyEvent

/**
 * Maps Android physical keyboard & gamepad key codes to:
 * 1) USB HID Keyboard Usage IDs (for Bluetooth HID zero-install control on Steam Machine)
 * 2) xdotool X11 key names (for Direct Ethernet / USB-C UDP bridge fallback)
 */
object HidKeyMapper {

    const val MOD_LEFT_CTRL: Int = 0x01
    const val MOD_LEFT_SHIFT: Int = 0x02
    const val MOD_LEFT_ALT: Int = 0x04
    const val MOD_LEFT_META: Int = 0x08

    fun modifierMaskForKey(nativeKeyCode: Int): Int = when (nativeKeyCode) {
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> MOD_LEFT_CTRL
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> MOD_LEFT_SHIFT
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> MOD_LEFT_ALT
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> MOD_LEFT_META
        else -> 0
    }

    fun toHidUsageId(nativeKeyCode: Int): Byte? {
        // Letters A..Z -> USB HID 0x04..0x1D
        if (nativeKeyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            return (0x04 + (nativeKeyCode - KeyEvent.KEYCODE_A)).toByte()
        }
        // Digits 1..9 -> 0x1E..0x26, 0 -> 0x27
        if (nativeKeyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
            return (0x1E + (nativeKeyCode - KeyEvent.KEYCODE_1)).toByte()
        }
        if (nativeKeyCode == KeyEvent.KEYCODE_0) return 0x27.toByte()

        // Function keys F1..F12 -> 0x3A..0x45
        if (nativeKeyCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12) {
            return (0x3A + (nativeKeyCode - KeyEvent.KEYCODE_F1)).toByte()
        }

        return when (nativeKeyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0x28.toByte()
            KeyEvent.KEYCODE_ESCAPE -> 0x29.toByte()
            KeyEvent.KEYCODE_DEL -> 0x2A.toByte() // Backspace
            KeyEvent.KEYCODE_TAB -> 0x2B.toByte()
            KeyEvent.KEYCODE_SPACE -> 0x2C.toByte()
            KeyEvent.KEYCODE_MINUS -> 0x2D.toByte()
            KeyEvent.KEYCODE_EQUALS -> 0x2E.toByte()
            KeyEvent.KEYCODE_LEFT_BRACKET -> 0x2F.toByte()
            KeyEvent.KEYCODE_RIGHT_BRACKET -> 0x30.toByte()
            KeyEvent.KEYCODE_BACKSLASH -> 0x31.toByte()
            KeyEvent.KEYCODE_SEMICOLON -> 0x33.toByte()
            KeyEvent.KEYCODE_APOSTROPHE -> 0x34.toByte()
            KeyEvent.KEYCODE_GRAVE -> 0x35.toByte()
            KeyEvent.KEYCODE_COMMA -> 0x36.toByte()
            KeyEvent.KEYCODE_PERIOD -> 0x37.toByte()
            KeyEvent.KEYCODE_SLASH -> 0x38.toByte()
            KeyEvent.KEYCODE_CAPS_LOCK -> 0x39.toByte()
            KeyEvent.KEYCODE_FORWARD_DEL -> 0x4C.toByte()
            KeyEvent.KEYCODE_MOVE_HOME -> 0x4A.toByte()
            KeyEvent.KEYCODE_MOVE_END -> 0x4D.toByte()
            KeyEvent.KEYCODE_PAGE_UP -> 0x4B.toByte()
            KeyEvent.KEYCODE_PAGE_DOWN -> 0x4E.toByte()
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0x4F.toByte()
            KeyEvent.KEYCODE_DPAD_LEFT -> 0x50.toByte()
            KeyEvent.KEYCODE_DPAD_DOWN -> 0x51.toByte()
            KeyEvent.KEYCODE_DPAD_UP -> 0x52.toByte()
            else -> null
        }
    }

    fun toXdotoolKeyName(nativeKeyCode: Int): String? {
        if (nativeKeyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            return ('a' + (nativeKeyCode - KeyEvent.KEYCODE_A)).toString()
        }
        if (nativeKeyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            return ('0' + (nativeKeyCode - KeyEvent.KEYCODE_0)).toString()
        }
        if (nativeKeyCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12) {
            return "F${1 + (nativeKeyCode - KeyEvent.KEYCODE_F1)}"
        }
        return when (nativeKeyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "Return"
            KeyEvent.KEYCODE_ESCAPE -> "Escape"
            KeyEvent.KEYCODE_DEL -> "BackSpace"
            KeyEvent.KEYCODE_FORWARD_DEL -> "Delete"
            KeyEvent.KEYCODE_TAB -> "Tab"
            KeyEvent.KEYCODE_SPACE -> "space"
            KeyEvent.KEYCODE_DPAD_UP -> "Up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> "Shift_L"
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> "Control_L"
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> "Alt_L"
            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> "Super_L"
            KeyEvent.KEYCODE_MINUS -> "minus"
            KeyEvent.KEYCODE_EQUALS -> "equal"
            KeyEvent.KEYCODE_LEFT_BRACKET -> "bracketleft"
            KeyEvent.KEYCODE_RIGHT_BRACKET -> "bracketright"
            KeyEvent.KEYCODE_BACKSLASH -> "backslash"
            KeyEvent.KEYCODE_SEMICOLON -> "semicolon"
            KeyEvent.KEYCODE_APOSTROPHE -> "apostrophe"
            KeyEvent.KEYCODE_GRAVE -> "grave"
            KeyEvent.KEYCODE_COMMA -> "comma"
            KeyEvent.KEYCODE_PERIOD -> "period"
            KeyEvent.KEYCODE_SLASH -> "slash"
            KeyEvent.KEYCODE_PAGE_UP -> "Prior"
            KeyEvent.KEYCODE_PAGE_DOWN -> "Next"
            KeyEvent.KEYCODE_MOVE_HOME -> "Home"
            KeyEvent.KEYCODE_MOVE_END -> "End"
            else -> null
        }
    }

    fun readableLabel(nativeKeyCode: Int): String {
        val raw = KeyEvent.keyCodeToString(nativeKeyCode)
        return raw.removePrefix("KEYCODE_")
    }
}
