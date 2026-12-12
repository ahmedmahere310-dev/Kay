package com.example.input

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import com.example.server.InboundEvent
import com.example.service.PointerOverlayManager
import com.example.service.TouchKeyAccessibilityService
import com.example.service.TouchKeyInputMethodService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ActivityLogEntry(
    val id: Long = System.currentTimeMillis() + (0..999).random(),
    val timestamp: String = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date()),
    val category: String, // "KEY", "MOUSE", "TOUCHBAR", "AUTH", "SYSTEM"
    val summary: String,
    val detail: String = ""
)

class InputDispatcher(private val context: Context) {

    companion object {
        private const val TAG = "InputDispatcher"
        private const val MAX_LOGS = 60
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val mainHandler = Handler(Looper.getMainLooper())

    val pointerManager = PointerOverlayManager(context)

    // Observable event logs for host UI
    private val _eventLogs = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    val eventLogs = _eventLogs.asStateFlow()

    // Configuration
    var pointerSensitivity: Float = 1.0f
    var showPointerOverlay: Boolean = true
        set(value) {
            field = value
            if (value) {
                pointerManager.showOverlay()
            } else {
                pointerManager.hideOverlay()
            }
        }

    init {
        if (showPointerOverlay) {
            pointerManager.showOverlay()
        }
    }

    fun log(category: String, summary: String, detail: String = "") {
        val entry = ActivityLogEntry(category = category, summary = summary, detail = detail)
        val current = _eventLogs.value.toMutableList()
        current.add(0, entry)
        if (current.size > MAX_LOGS) {
            _eventLogs.value = current.take(MAX_LOGS)
        } else {
            _eventLogs.value = current
        }
    }

    fun clearLogs() {
        _eventLogs.value = emptyList()
    }

    fun dispatch(event: InboundEvent) {
        when (event) {
            is InboundEvent.KeyDown -> handleKeyDown(event)
            is InboundEvent.KeyUp -> handleKeyUp(event)
            is InboundEvent.TextInput -> handleTextInput(event.text)
            is InboundEvent.MouseMove -> handleMouseMove(event.dx, event.dy)
            is InboundEvent.MouseClick -> handleMouseClick(event.button, event.action)
            is InboundEvent.MouseScroll -> handleMouseScroll(event.dx, event.dy)
            is InboundEvent.TouchbarAction -> handleTouchbar(event.action)
            is InboundEvent.ReleaseAllKeys -> releaseAllHeldKeys()
            else -> {}
        }
    }

    val shellEngine = ShellInputEngine.getOrCreate()

    private fun handleKeyDown(event: InboundEvent.KeyDown) {
        val androidKeyCode = KeycodeMapper.toAndroidKeyCode(event.code)
        log("KEY_DOWN", event.key.ifBlank { event.code }, "Code: ${event.code} (Android: $androidKeyCode)")

        // 1. Hardware Cable Simulation via Shell Engine
        if (shellEngine.isEnabled && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            shellEngine.sendKeyevent(androidKeyCode)
        }

        // 2. Hardware-compatible IME Key Down
        val ime = TouchKeyInputMethodService.instance
        if (ime != null) {
            if (event.code == "Backspace") {
                ime.sendBackspace()
                return
            } else if (event.code == "Enter") {
                ime.sendEnter()
                return
            } else if (androidKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
                ime.sendKeyDown(androidKeyCode, event.modifiers)
                return
            }
        }

        // Single printable character fallback
        if (event.key.length == 1 && !event.modifiers.ctrl && !event.modifiers.alt && !event.modifiers.meta) {
            handleTextInput(event.key)
        }
    }

    private fun handleKeyUp(event: InboundEvent.KeyUp) {
        val androidKeyCode = KeycodeMapper.toAndroidKeyCode(event.code)
        log("KEY_UP", event.key.ifBlank { event.code }, "Code: ${event.code}")

        val ime = TouchKeyInputMethodService.instance
        if (ime != null && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            ime.sendKeyUp(androidKeyCode, event.modifiers)
        }
    }

    fun handleTextInput(text: String) {
        if (text.isEmpty()) return
        log("TEXT", text, "Length: ${text.length}")

        // 1. Hardware shell input text
        if (shellEngine.isEnabled) {
            shellEngine.sendText(text)
        }

        // 2. Try active InputMethodService
        val ime = TouchKeyInputMethodService.instance
        if (ime != null) {
            ime.commitText(text)
            return
        }

        // 3. Try active AccessibilityService
        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null) {
            val injected = a11y.injectTextIntoFocused(text)
            if (injected) return
        }

        // 4. Fallback: Copy to clipboard so user can instantly paste
        mainHandler.post {
            try {
                val clip = ClipData.newPlainText("TouchKey Input", text)
                clipboardManager.setPrimaryClip(clip)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to copy to clipboard", e)
            }
        }
    }

    private fun handleMouseMove(dx: Float, dy: Float) {
        pointerManager.moveBy(dx, dy, pointerSensitivity)
    }

    private fun handleMouseClick(button: String, action: String) {
        pointerManager.triggerClickAnimation()
        val curX = pointerManager.cursorX
        val curY = pointerManager.cursorY

        log("CLICK", "$button $action", "Coordinates: (${curX.toInt()}, ${curY.toInt()})")

        // 1. Hardware shell tap
        if (shellEngine.isEnabled && button == "left") {
            shellEngine.sendTap(curX, curY)
        }

        // 2. Accessibility tap
        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null) {
            when (action) {
                "double" -> a11y.dispatchDoubleTap(curX, curY)
                "click", "down" -> {
                    if (button == "right") {
                        // On Android / Windows emulators, right-click naturally maps to Back or Context Menu
                        a11y.performGlobal(AccessibilityService.GLOBAL_ACTION_BACK)
                    } else {
                        a11y.dispatchTap(curX, curY)
                    }
                }
            }
        } else if (!shellEngine.isEnabled) {
            log("WARNING", "Accessibility disabled", "Enable TouchKey in Accessibility Settings to allow clicks")
        }
    }

    private fun handleMouseScroll(dx: Float, dy: Float) {
        val curX = pointerManager.cursorX
        val curY = pointerManager.cursorY
        log("SCROLL", "dx: ${dx.toInt()}, dy: ${dy.toInt()}", "at (${curX.toInt()}, ${curY.toInt()})")

        if (shellEngine.isEnabled) {
            shellEngine.sendSwipe(curX, curY, curX - dx * 3f, curY - dy * 3f, 100L)
        }

        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null) {
            a11y.dispatchScroll(curX, curY, dx * 3f, dy * 3f)
        } else if (!shellEngine.isEnabled) {
            log("WARNING", "Accessibility disabled", "Enable TouchKey in Accessibility Settings to allow scroll")
        }
    }

    private fun handleTouchbar(action: String) {
        log("TOUCHBAR", action.uppercase())
        val a11y = TouchKeyAccessibilityService.instance

        when (action) {
            "volume_up" -> {
                audioManager.adjustSuggestedStreamVolume(
                    AudioManager.ADJUST_RAISE,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    AudioManager.FLAG_SHOW_UI
                )
            }
            "volume_down" -> {
                audioManager.adjustSuggestedStreamVolume(
                    AudioManager.ADJUST_LOWER,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    AudioManager.FLAG_SHOW_UI
                )
            }
            "mute" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    audioManager.adjustSuggestedStreamVolume(
                        AudioManager.ADJUST_TOGGLE_MUTE,
                        AudioManager.USE_DEFAULT_STREAM_TYPE,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
            }
            "home" -> {
                a11y?.performGlobal(AccessibilityService.GLOBAL_ACTION_HOME)
            }
            "back" -> {
                a11y?.performGlobal(AccessibilityService.GLOBAL_ACTION_BACK)
            }
            "recents" -> {
                a11y?.performGlobal(AccessibilityService.GLOBAL_ACTION_RECENTS)
            }
            "notifications" -> {
                a11y?.performGlobal(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            }
            "quick_settings" -> {
                a11y?.performGlobal(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            }
            "lock" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    a11y?.performGlobal(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                }
            }
            "media_play_pause" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
            "media_next" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            }
            "media_prev" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            }
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        try {
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch media key $keyCode", e)
        }
    }

    fun releaseAllHeldKeys() {
        log("SYSTEM", "Release all held keys", "Client disconnected / blur")
    }
}
