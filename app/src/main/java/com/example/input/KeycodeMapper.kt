package com.example.input

import android.view.KeyEvent

object KeycodeMapper {

    private val codeMap = mapOf(
        // Letter keys
        "KeyA" to KeyEvent.KEYCODE_A,
        "KeyB" to KeyEvent.KEYCODE_B,
        "KeyC" to KeyEvent.KEYCODE_C,
        "KeyD" to KeyEvent.KEYCODE_D,
        "KeyE" to KeyEvent.KEYCODE_E,
        "KeyF" to KeyEvent.KEYCODE_F,
        "KeyG" to KeyEvent.KEYCODE_G,
        "KeyH" to KeyEvent.KEYCODE_H,
        "KeyI" to KeyEvent.KEYCODE_I,
        "KeyJ" to KeyEvent.KEYCODE_J,
        "KeyK" to KeyEvent.KEYCODE_K,
        "KeyL" to KeyEvent.KEYCODE_L,
        "KeyM" to KeyEvent.KEYCODE_M,
        "KeyN" to KeyEvent.KEYCODE_N,
        "KeyO" to KeyEvent.KEYCODE_O,
        "KeyP" to KeyEvent.KEYCODE_P,
        "KeyQ" to KeyEvent.KEYCODE_Q,
        "KeyR" to KeyEvent.KEYCODE_R,
        "KeyS" to KeyEvent.KEYCODE_S,
        "KeyT" to KeyEvent.KEYCODE_T,
        "KeyU" to KeyEvent.KEYCODE_U,
        "KeyV" to KeyEvent.KEYCODE_V,
        "KeyW" to KeyEvent.KEYCODE_W,
        "KeyX" to KeyEvent.KEYCODE_X,
        "KeyY" to KeyEvent.KEYCODE_Y,
        "KeyZ" to KeyEvent.KEYCODE_Z,

        // Number row
        "Digit0" to KeyEvent.KEYCODE_0,
        "Digit1" to KeyEvent.KEYCODE_1,
        "Digit2" to KeyEvent.KEYCODE_2,
        "Digit3" to KeyEvent.KEYCODE_3,
        "Digit4" to KeyEvent.KEYCODE_4,
        "Digit5" to KeyEvent.KEYCODE_5,
        "Digit6" to KeyEvent.KEYCODE_6,
        "Digit7" to KeyEvent.KEYCODE_7,
        "Digit8" to KeyEvent.KEYCODE_8,
        "Digit9" to KeyEvent.KEYCODE_9,

        // Function keys
        "F1" to KeyEvent.KEYCODE_F1,
        "F2" to KeyEvent.KEYCODE_F2,
        "F3" to KeyEvent.KEYCODE_F3,
        "F4" to KeyEvent.KEYCODE_F4,
        "F5" to KeyEvent.KEYCODE_F5,
        "F6" to KeyEvent.KEYCODE_F6,
        "F7" to KeyEvent.KEYCODE_F7,
        "F8" to KeyEvent.KEYCODE_F8,
        "F9" to KeyEvent.KEYCODE_F9,
        "F10" to KeyEvent.KEYCODE_F10,
        "F11" to KeyEvent.KEYCODE_F11,
        "F12" to KeyEvent.KEYCODE_F12,

        // Standard actions
        "Escape" to KeyEvent.KEYCODE_ESCAPE,
        "Tab" to KeyEvent.KEYCODE_TAB,
        "CapsLock" to KeyEvent.KEYCODE_CAPS_LOCK,
        "Backspace" to KeyEvent.KEYCODE_DEL,
        "Enter" to KeyEvent.KEYCODE_ENTER,
        "Space" to KeyEvent.KEYCODE_SPACE,
        "Delete" to KeyEvent.KEYCODE_FORWARD_DEL,
        "Insert" to KeyEvent.KEYCODE_INSERT,

        // Modifiers
        "ShiftLeft" to KeyEvent.KEYCODE_SHIFT_LEFT,
        "ShiftRight" to KeyEvent.KEYCODE_SHIFT_RIGHT,
        "ControlLeft" to KeyEvent.KEYCODE_CTRL_LEFT,
        "ControlRight" to KeyEvent.KEYCODE_CTRL_RIGHT,
        "AltLeft" to KeyEvent.KEYCODE_ALT_LEFT,
        "AltRight" to KeyEvent.KEYCODE_ALT_RIGHT,
        "MetaLeft" to KeyEvent.KEYCODE_META_LEFT,
        "MetaRight" to KeyEvent.KEYCODE_META_RIGHT,
        "ContextMenu" to KeyEvent.KEYCODE_MENU,

        // Navigation
        "ArrowUp" to KeyEvent.KEYCODE_DPAD_UP,
        "ArrowDown" to KeyEvent.KEYCODE_DPAD_DOWN,
        "ArrowLeft" to KeyEvent.KEYCODE_DPAD_LEFT,
        "ArrowRight" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "Home" to KeyEvent.KEYCODE_MOVE_HOME,
        "End" to KeyEvent.KEYCODE_MOVE_END,
        "PageUp" to KeyEvent.KEYCODE_PAGE_UP,
        "PageDown" to KeyEvent.KEYCODE_PAGE_DOWN,

        // Punctuation & Symbols
        "Backquote" to KeyEvent.KEYCODE_GRAVE,
        "Minus" to KeyEvent.KEYCODE_MINUS,
        "Equal" to KeyEvent.KEYCODE_EQUALS,
        "BracketLeft" to KeyEvent.KEYCODE_LEFT_BRACKET,
        "BracketRight" to KeyEvent.KEYCODE_RIGHT_BRACKET,
        "Backslash" to KeyEvent.KEYCODE_BACKSLASH,
        "Semicolon" to KeyEvent.KEYCODE_SEMICOLON,
        "Quote" to KeyEvent.KEYCODE_APOSTROPHE,
        "Comma" to KeyEvent.KEYCODE_COMMA,
        "Period" to KeyEvent.KEYCODE_PERIOD,
        "Slash" to KeyEvent.KEYCODE_SLASH,

        // Media & Volume
        "VolumeUp" to KeyEvent.KEYCODE_VOLUME_UP,
        "VolumeDown" to KeyEvent.KEYCODE_VOLUME_DOWN,
        "VolumeMute" to KeyEvent.KEYCODE_VOLUME_MUTE,
        "MediaTrackPrevious" to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        "MediaTrackNext" to KeyEvent.KEYCODE_MEDIA_NEXT,
        "MediaPlayPause" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        "PrintScreen" to KeyEvent.KEYCODE_SYSRQ,
        "ScrollLock" to KeyEvent.KEYCODE_SCROLL_LOCK,
        "Pause" to KeyEvent.KEYCODE_BREAK
    )

    fun toAndroidKeyCode(webCode: String): Int {
        return codeMap[webCode] ?: KeyEvent.KEYCODE_UNKNOWN
    }
}
