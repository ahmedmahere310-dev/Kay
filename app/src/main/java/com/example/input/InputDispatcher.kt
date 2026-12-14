package com.example.input

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import com.example.bluetooth.BluetoothHidBridge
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
        private val NON_TEXT_KEY_CODES = setOf(
            "Escape", "Tab", "CapsLock", "Backspace", "Enter", "Delete", "Insert",
            "Home", "End", "PageUp", "PageDown", "ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight",
            "ShiftLeft", "ShiftRight", "ControlLeft", "ControlRight", "AltLeft", "AltRight",
            "MetaLeft", "MetaRight", "ContextMenu", "PrintScreen", "ScrollLock", "Pause",
            "VolumeUp", "VolumeDown", "VolumeMute", "MediaTrackPrevious", "MediaTrackNext", "MediaPlayPause"
        )
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val mainHandler = Handler(Looper.getMainLooper())

    val pointerManager = PointerOverlayManager(context)
    val systemDriver = SystemDriverClient(context)
    val bluetoothHidBridge = BluetoothHidBridge.getInstance(context)

    // Observable event logs for host UI
    private val _eventLogs = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    val eventLogs = _eventLogs.asStateFlow()

    // Configuration
    var pointerSensitivity: Float = 1.0f
    var showPointerOverlay: Boolean = true
        set(value) {
            field = value
            if (value && !bluetoothHidBridge.isConnectedToHost) {
                pointerManager.showOverlay()
            } else {
                pointerManager.hideOverlay()
            }
        }

    init {
        if (showPointerOverlay && !bluetoothHidBridge.isConnectedToHost) {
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
            is InboundEvent.OpenUrl -> handleOpenUrl(event.url)
            is InboundEvent.ReleaseAllKeys -> releaseAllHeldKeys()
            else -> {}
        }
    }

    val shellEngine = ShellInputEngine.getOrCreate()

    private var isLeftMouseHeld = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var lastScrollDispatchTime = 0L
    private var pendingScrollDx = 0f
    private var pendingScrollDy = 0f

    private fun isPrintableTextEvent(event: InboundEvent.KeyDown, hasModifier: Boolean): Boolean {
        if (hasModifier) return false
        if (event.code.startsWith("F")) return false
        if (event.code in NON_TEXT_KEY_CODES) return false
        if (event.key.isEmpty()) return false
        return event.key.none { it.isISOControl() }
    }

    private fun handleKeyDown(event: InboundEvent.KeyDown) {
        val androidKeyCode = KeycodeMapper.toAndroidKeyCode(event.code)
        log("KEY_DOWN", event.key.ifBlank { event.code }, "Code: ${event.code} (Android: $androidKeyCode)")

        // 0. Bluetooth HID Relay Mode (Bridge Phone -> Target Tablet over Bluetooth)
        if (bluetoothHidBridge.isConnectedToHost) {
            bluetoothHidBridge.sendKeyDown(event.code, event.modifiers)
            return
        }

        val hasModifier = event.modifiers.ctrl || event.modifiers.alt || event.modifiers.meta
        val isNonAscii = event.key.length == 1 && event.key[0].code > 127

        // 1. Native System Driver (ADB Shell / Root InputManager Injection — acts like USB cable)
        if (systemDriver.isConnected) {
            if (!isNonAscii) {
                if (androidKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
                    systemDriver.sendKey(isDown = true, keyCode = androidKeyCode, modifiers = event.modifiers)
                    return
                } else if (event.key.length == 1 && !hasModifier) {
                    systemDriver.sendAsciiText(event.key)
                    return
                }
            }
        }

        // 2. Hardware Cable Simulation via Privileged Shell Engine (Root / ADB fallback)
        if (shellEngine.isEnabled && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN && !isNonAscii) {
            shellEngine.sendKeyevent(androidKeyCode)
            return
        }

        // 3. Active TouchKey IME InputConnection (commitText for English/Arabic chars + KeyEvent for specials/combos)
        val ime = TouchKeyInputMethodService.instance
        if (ime != null && ime.hasActiveConnection()) {
            when {
                isPrintableTextEvent(event, hasModifier) -> {
                    ime.commitText(event.key)
                    return
                }
                event.code == "Backspace" && !hasModifier -> {
                    ime.sendBackspace()
                    return
                }
                event.code == "Enter" && !hasModifier -> {
                    ime.sendEnter()
                    return
                }
                androidKeyCode != KeyEvent.KEYCODE_UNKNOWN -> {
                    val effectiveModifiers = if (!event.modifiers.shift && event.key.length == 1 && event.key[0].isUpperCase()) {
                        event.modifiers.copy(shift = true)
                    } else {
                        event.modifiers
                    }
                    ime.sendKeyDown(androidKeyCode, effectiveModifiers)
                    return
                }
            }
        }

        // 4. Accessibility Service Fallback (works even when TouchKey IME is not active)
        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null) {
            when {
                event.code == "Backspace" -> {
                    if (a11y.deleteCharInFocused()) return
                }
                event.code == "Enter" -> {
                    if (a11y.sendEnterInFocused()) return
                }
                event.code == "Space" -> {
                    if (a11y.injectTextIntoFocused(" ")) return
                }
                isPrintableTextEvent(event, hasModifier) -> {
                    if (a11y.injectTextIntoFocused(event.key)) return
                }
            }
        }

        // 5. Single printable character clipboard fallback
        if (isPrintableTextEvent(event, hasModifier)) {
            handleTextInput(event.key)
        }
    }

    private fun handleKeyUp(event: InboundEvent.KeyUp) {
        val androidKeyCode = KeycodeMapper.toAndroidKeyCode(event.code)
        log("KEY_UP", event.key.ifBlank { event.code }, "Code: ${event.code}")

        if (bluetoothHidBridge.isConnectedToHost) {
            bluetoothHidBridge.sendKeyUp(event.code, event.modifiers)
            return
        }

        if (systemDriver.isConnected && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            systemDriver.sendKey(isDown = false, keyCode = androidKeyCode, modifiers = event.modifiers)
            return
        }

        val hasModifier = event.modifiers.ctrl || event.modifiers.alt || event.modifiers.meta
        val isSpecialOrCombo = hasModifier || event.code.startsWith("F") || event.code in NON_TEXT_KEY_CODES
        val ime = TouchKeyInputMethodService.instance
        if (ime != null && ime.hasActiveConnection() && isSpecialOrCombo && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN &&
            event.code != "Backspace" && event.code != "Enter"
        ) {
            ime.sendKeyUp(androidKeyCode, event.modifiers)
        }
    }

    fun handleTextInput(text: String) {
        if (text.isEmpty()) return
        log("TEXT", text, "Length: ${text.length}")

        if (bluetoothHidBridge.isConnectedToHost) {
            bluetoothHidBridge.sendAsciiText(text)
            return
        }

        val isAscii = text.all { it.code <= 127 }
        if (systemDriver.isConnected && isAscii) {
            systemDriver.sendAsciiText(text)
            return
        }

        // 1. Hardware shell input text
        if (shellEngine.isEnabled && isAscii) {
            shellEngine.sendText(text)
            return
        }

        // 2. Try active InputMethodService
        val ime = TouchKeyInputMethodService.instance
        if (ime != null && ime.hasActiveConnection() && ime.commitText(text)) {
            return
        }

        // 3. Try active AccessibilityService (inserts/appends without overwriting)
        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null && a11y.injectTextIntoFocused(text)) {
            return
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
        if (bluetoothHidBridge.isConnectedToHost) {
            if (pointerManager.isOverlayAttached) {
                pointerManager.hideOverlay()
            }
            bluetoothHidBridge.sendMouseMove(dx * pointerSensitivity, dy * pointerSensitivity)
            return
        }

        pointerManager.moveBy(dx, dy, pointerSensitivity)
        if (systemDriver.isConnected) {
            systemDriver.sendMouseMoveTo(pointerManager.cursorX, pointerManager.cursorY)
        }
    }

    private fun handleMouseClick(button: String, action: String) {
        if (bluetoothHidBridge.isConnectedToHost) {
            log("BT_CLICK", "$button $action", "Bluetooth HID -> ${bluetoothHidBridge.state.value.connectedDeviceName ?: "Target"}")
            bluetoothHidBridge.sendMouseClick(button, action)
            return
        }

        if (action != "up") {
            pointerManager.triggerClickAnimation()
        }
        val (curX, curY) = pointerManager.getDispatchCoordinates()

        if (systemDriver.isConnected) {
            log("SYS_CLICK", "$button $action", "System Mouse (${systemDriver.driverMode}) at (${curX.toInt()}, ${curY.toInt()})")
            systemDriver.sendMouseClick(button, action, curX, curY)
            return
        }

        log("CLICK", "$button $action", "Coordinates: (${curX.toInt()}, ${curY.toInt()})")

        // 1. Hardware shell tap
        if (shellEngine.isEnabled && button == "left" && (action == "click" || action == "down")) {
            shellEngine.sendTap(curX, curY)
            return
        }

        // 2. Accessibility gestures (supports taps, double-taps, hold-to-drag, and long-press right-click)
        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null) {
            if (button == "right") {
                if (action == "click" || action == "down") {
                    a11y.dispatchLongPress(curX, curY)
                }
            } else {
                when (action) {
                    "double" -> a11y.dispatchDoubleTap(curX, curY)
                    "click" -> a11y.dispatchTap(curX, curY)
                    "down" -> {
                        dragStartX = curX
                        dragStartY = curY
                        isLeftMouseHeld = true
                    }
                    "up" -> {
                        if (isLeftMouseHeld) {
                            isLeftMouseHeld = false
                            val dragDistance = kotlin.math.hypot(curX - dragStartX, curY - dragStartY)
                            if (dragDistance > 12f) {
                                a11y.dispatchDrag(dragStartX, dragStartY, curX, curY)
                            } else {
                                a11y.dispatchTap(curX, curY)
                            }
                        }
                    }
                }
            }
        } else if (!shellEngine.isEnabled) {
            log("WARNING", "Accessibility disabled", "Enable TouchKey in Accessibility Settings to allow clicks")
        }
    }

    private fun handleMouseScroll(dx: Float, dy: Float) {
        if (bluetoothHidBridge.isConnectedToHost) {
            log("BT_SCROLL", "dy: ${dy.toInt()}", "Bluetooth HID")
            bluetoothHidBridge.sendMouseScroll(dy)
            return
        }

        val (curX, curY) = pointerManager.getDispatchCoordinates()

        if (systemDriver.isConnected) {
            log("SYS_SCROLL", "dx: ${dx.toInt()}, dy: ${dy.toInt()}", "System Mouse at (${curX.toInt()}, ${curY.toInt()})")
            systemDriver.sendMouseScroll(dx, dy, curX, curY)
            return
        }

        pendingScrollDx += dx * 3f
        pendingScrollDy += dy * 3f
        val now = System.currentTimeMillis()
        if (now - lastScrollDispatchTime < 120L && kotlin.math.hypot(pendingScrollDx, pendingScrollDy) < 40f) {
            return
        }
        val scrollDx = pendingScrollDx
        val scrollDy = pendingScrollDy
        pendingScrollDx = 0f
        pendingScrollDy = 0f
        lastScrollDispatchTime = now

        log("SCROLL", "dx: ${scrollDx.toInt()}, dy: ${scrollDy.toInt()}", "at (${curX.toInt()}, ${curY.toInt()})")

        if (shellEngine.isEnabled) {
            shellEngine.sendSwipe(curX, curY, curX - scrollDx, curY - scrollDy, 100L)
        }

        val a11y = TouchKeyAccessibilityService.instance
        if (a11y != null) {
            a11y.dispatchScroll(curX, curY, scrollDx, scrollDy)
        } else if (!shellEngine.isEnabled) {
            log("WARNING", "Accessibility disabled", "Enable TouchKey in Accessibility Settings to allow scroll")
        }
    }

    private fun handleTouchbar(action: String) {
        log("TOUCHBAR", action.uppercase())
        if (bluetoothHidBridge.isConnectedToHost && bluetoothHidBridge.sendTouchbarAction(action)) {
            return
        }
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

    private fun handleOpenUrl(rawUrl: String) {
        val normalized = rawUrl.trim()
        val finalUrl = when {
            normalized.startsWith("https://", ignoreCase = true) ||
                normalized.startsWith("http://", ignoreCase = true) -> normalized
            normalized.contains(".") && !normalized.contains(" ") -> "https://$normalized"
            else -> return
        }
        log("OPEN_URL", finalUrl)
        mainHandler.post {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(finalUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open URL on host: $finalUrl", e)
            }
        }
    }

    fun releaseAllHeldKeys() {
        isLeftMouseHeld = false
        bluetoothHidBridge.releaseAll()
        systemDriver.releaseAll()
        TouchKeyInputMethodService.instance?.releaseAllHeldKeys()
        log("SYSTEM", "Release all held keys", "Client disconnected / blur")
    }
}
