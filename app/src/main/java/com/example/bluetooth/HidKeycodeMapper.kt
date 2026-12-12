package com.example.bluetooth

import com.example.server.Modifiers

/**
 * Maps browser KeyboardEvent.code strings and printable ASCII characters to
 * USB HID Usage Page 0x07 (Keyboard/Keypad) usage IDs and modifier bitmasks.
 */
object HidKeycodeMapper {

    const val MOD_LEFT_CTRL: Int = 0x01
    const val MOD_LEFT_SHIFT: Int = 0x02
    const val MOD_LEFT_ALT: Int = 0x04
    const val MOD_LEFT_META: Int = 0x08

    private val codeMap: Map<String, Int> = mapOf(
        // Letters
        "KeyA" to 0x04, "KeyB" to 0x05, "KeyC" to 0x06, "KeyD" to 0x07,
        "KeyE" to 0x08, "KeyF" to 0x09, "KeyG" to 0x0A, "KeyH" to 0x0B,
        "KeyI" to 0x0C, "KeyJ" to 0x0D, "KeyK" to 0x0E, "KeyL" to 0x0F,
        "KeyM" to 0x10, "KeyN" to 0x11, "KeyO" to 0x12, "KeyP" to 0x13,
        "KeyQ" to 0x14, "KeyR" to 0x15, "KeyS" to 0x16, "KeyT" to 0x17,
        "KeyU" to 0x18, "KeyV" to 0x19, "KeyW" to 0x1A, "KeyX" to 0x1B,
        "KeyY" to 0x1C, "KeyZ" to 0x1D,

        // Top Row Digits
        "Digit1" to 0x1E, "Digit2" to 0x1F, "Digit3" to 0x20, "Digit4" to 0x21,
        "Digit5" to 0x22, "Digit6" to 0x23, "Digit7" to 0x24, "Digit8" to 0x25,
        "Digit9" to 0x26, "Digit0" to 0x27,

        // Control & Whitespace
        "Enter" to 0x28,
        "NumpadEnter" to 0x58,
        "Escape" to 0x29,
        "Backspace" to 0x2A,
        "Tab" to 0x2B,
        "Space" to 0x2C,

        // Punctuation & Symbols
        "Minus" to 0x2D,
        "Equal" to 0x2E,
        "BracketLeft" to 0x2F,
        "BracketRight" to 0x30,
        "Backslash" to 0x31,
        "Semicolon" to 0x33,
        "Quote" to 0x34,
        "Backquote" to 0x35,
        "Comma" to 0x36,
        "Period" to 0x37,
        "Slash" to 0x38,
        "CapsLock" to 0x39,

        // Function Keys
        "F1" to 0x3A, "F2" to 0x3B, "F3" to 0x3C, "F4" to 0x3D,
        "F5" to 0x3E, "F6" to 0x3F, "F7" to 0x40, "F8" to 0x41,
        "F9" to 0x42, "F10" to 0x43, "F11" to 0x44, "F12" to 0x45,

        // Navigation & System
        "PrintScreen" to 0x46,
        "ScrollLock" to 0x47,
        "Pause" to 0x48,
        "Insert" to 0x49,
        "Home" to 0x4A,
        "PageUp" to 0x4B,
        "Delete" to 0x4C,
        "End" to 0x4D,
        "PageDown" to 0x4E,
        "ArrowRight" to 0x4F,
        "ArrowLeft" to 0x50,
        "ArrowDown" to 0x51,
        "ArrowUp" to 0x52,

        // Numpad
        "NumLock" to 0x53,
        "NumpadDivide" to 0x54,
        "NumpadMultiply" to 0x55,
        "NumpadSubtract" to 0x56,
        "NumpadAdd" to 0x57,
        "Numpad1" to 0x59, "Numpad2" to 0x5A, "Numpad3" to 0x5B,
        "Numpad4" to 0x5C, "Numpad5" to 0x5D, "Numpad6" to 0x5E,
        "Numpad7" to 0x5F, "Numpad8" to 0x60, "Numpad9" to 0x61,
        "Numpad0" to 0x62,
        "NumpadDecimal" to 0x63,
        "ContextMenu" to 0x65
    )

    fun toHidUsage(code: String): Byte? {
        val usage = codeMap[code] ?: return null
        return usage.toByte()
    }

    fun modifierMask(modifiers: Modifiers, code: String = ""): Int {
        var mask = 0
        if (modifiers.ctrl || code == "ControlLeft") mask = mask or MOD_LEFT_CTRL
        if (modifiers.shift || code == "ShiftLeft") mask = mask or MOD_LEFT_SHIFT
        if (modifiers.alt || code == "AltLeft") mask = mask or MOD_LEFT_ALT
        if (modifiers.meta || code == "MetaLeft") mask = mask or MOD_LEFT_META
        if (code == "ControlRight") mask = mask or 0x10
        if (code == "ShiftRight") mask = mask or 0x20
        if (code == "AltRight") mask = mask or 0x40
        if (code == "MetaRight") mask = mask or 0x80
        return mask
    }

    fun isModifierOnlyCode(code: String): Boolean {
        return code == "ControlLeft" || code == "ControlRight" ||
            code == "ShiftLeft" || code == "ShiftRight" ||
            code == "AltLeft" || code == "AltRight" ||
            code == "MetaLeft" || code == "MetaRight"
    }

    /**
     * Converts a printable ASCII character into Pair(modifierByte, hidUsageByte).
     */
    fun asciiToHidKey(ch: Char): Pair<Byte, Byte>? {
        return when (ch) {
            in 'a'..'z' -> Pair(0x00.toByte(), (0x04 + (ch - 'a')).toByte())
            in 'A'..'Z' -> Pair(MOD_LEFT_SHIFT.toByte(), (0x04 + (ch - 'A')).toByte())
            '1' -> Pair(0x00.toByte(), 0x1E.toByte())
            '2' -> Pair(0x00.toByte(), 0x1F.toByte())
            '3' -> Pair(0x00.toByte(), 0x20.toByte())
            '4' -> Pair(0x00.toByte(), 0x21.toByte())
            '5' -> Pair(0x00.toByte(), 0x22.toByte())
            '6' -> Pair(0x00.toByte(), 0x23.toByte())
            '7' -> Pair(0x00.toByte(), 0x24.toByte())
            '8' -> Pair(0x00.toByte(), 0x25.toByte())
            '9' -> Pair(0x00.toByte(), 0x26.toByte())
            '0' -> Pair(0x00.toByte(), 0x27.toByte())
            '!' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x1E.toByte())
            '@' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x1F.toByte())
            '#' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x20.toByte())
            '$' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x21.toByte())
            '%' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x22.toByte())
            '^' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x23.toByte())
            '&' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x24.toByte())
            '*' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x25.toByte())
            '(' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x26.toByte())
            ')' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x27.toByte())
            '\n', '\r' -> Pair(0x00.toByte(), 0x28.toByte())
            '\t' -> Pair(0x00.toByte(), 0x2B.toByte())
            ' ' -> Pair(0x00.toByte(), 0x2C.toByte())
            '-' -> Pair(0x00.toByte(), 0x2D.toByte())
            '_' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x2D.toByte())
            '=' -> Pair(0x00.toByte(), 0x2E.toByte())
            '+' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x2E.toByte())
            '[' -> Pair(0x00.toByte(), 0x2F.toByte())
            '{' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x2F.toByte())
            ']' -> Pair(0x00.toByte(), 0x30.toByte())
            '}' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x30.toByte())
            '\\' -> Pair(0x00.toByte(), 0x31.toByte())
            '|' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x31.toByte())
            ';' -> Pair(0x00.toByte(), 0x33.toByte())
            ':' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x33.toByte())
            '\'' -> Pair(0x00.toByte(), 0x34.toByte())
            '"' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x34.toByte())
            '`' -> Pair(0x00.toByte(), 0x35.toByte())
            '~' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x35.toByte())
            ',' -> Pair(0x00.toByte(), 0x36.toByte())
            '<' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x36.toByte())
            '.' -> Pair(0x00.toByte(), 0x37.toByte())
            '>' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x37.toByte())
            '/' -> Pair(0x00.toByte(), 0x38.toByte())
            '?' -> Pair(MOD_LEFT_SHIFT.toByte(), 0x38.toByte())
            else -> null
        }
    }
}
