package com.example.service

import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.example.server.Modifiers
import java.util.concurrent.ConcurrentHashMap

class TouchKeyInputMethodService : InputMethodService() {

    companion object {
        private const val TAG = "TouchKeyIME"
        @Volatile
        var instance: TouchKeyInputMethodService? = null
            private set
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val heldKeyEvents = ConcurrentHashMap<Int, Long>()

    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.i(TAG, "TouchKey IME Service Created")
    }

    override fun onCreateInputView(): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12161F"))
            setPadding(32, 24, 32, 24)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val title = TextView(this).apply {
            text = "TOUCHKEY HARDWARE-COMPATIBLE IME"
            setTextColor(Color.parseColor("#4DEEEA"))
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(this).apply {
            text = "Active — Forwarding hardware key events, hold states & text to active window"
            setTextColor(Color.parseColor("#A0AEC0"))
            textSize = 12f
            gravity = Gravity.CENTER
        }

        layout.addView(title)
        layout.addView(subtitle)
        return layout
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        instance = this
    }

    override fun onDestroy() {
        releaseAllHeldKeys()
        if (instance == this) {
            instance = null
        }
        super.onDestroy()
        Log.i(TAG, "TouchKey IME Service Destroyed")
    }

    fun hasActiveConnection(): Boolean {
        return currentInputConnection != null
    }

    fun commitText(text: String): Boolean {
        if (currentInputConnection == null) return false
        return try {
            mainHandler.post {
                currentInputConnection?.commitText(text, 1)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to commit text: $text", e)
            false
        }
    }

    fun sendKeyDown(keyCode: Int, modifiers: Modifiers = Modifiers()): Boolean {
        if (currentInputConnection == null) return false
        return try {
            val now = SystemClock.uptimeMillis()
            heldKeyEvents[keyCode] = now
            val metaState = buildMetaState(modifiers)

            mainHandler.post {
                val ic = currentInputConnection ?: return@post
                val downEvent = KeyEvent(
                    now,
                    now,
                    KeyEvent.ACTION_DOWN,
                    keyCode,
                    0,
                    metaState,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0,
                    KeyEvent.FLAG_FROM_SYSTEM
                )
                ic.sendKeyEvent(downEvent)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send key down $keyCode", e)
            false
        }
    }

    fun sendKeyUp(keyCode: Int, modifiers: Modifiers = Modifiers()): Boolean {
        if (currentInputConnection == null) return false
        return try {
            val downTime = heldKeyEvents.remove(keyCode) ?: SystemClock.uptimeMillis()
            val eventTime = SystemClock.uptimeMillis()
            val metaState = buildMetaState(modifiers)

            mainHandler.post {
                val ic = currentInputConnection ?: return@post
                val upEvent = KeyEvent(
                    downTime,
                    eventTime,
                    KeyEvent.ACTION_UP,
                    keyCode,
                    0,
                    metaState,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0,
                    KeyEvent.FLAG_FROM_SYSTEM
                )
                ic.sendKeyEvent(upEvent)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send key up $keyCode", e)
            false
        }
    }

    fun sendBackspace(): Boolean {
        if (currentInputConnection == null) return false
        return try {
            mainHandler.post {
                val ic = currentInputConnection ?: return@post
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(1, 0)
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send backspace", e)
            false
        }
    }

    fun sendEnter(): Boolean {
        if (currentInputConnection == null) return false
        return try {
            val now = SystemClock.uptimeMillis()
            mainHandler.post {
                val ic = currentInputConnection ?: return@post
                val editorInfo = currentInputEditorInfo
                if (editorInfo != null && (editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_NONE) {
                    val action = editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
                    ic.performEditorAction(action)
                } else {
                    ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM))
                    ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM))
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send enter", e)
            false
        }
    }

    fun releaseAllHeldKeys() {
        val keys = heldKeyEvents.keys.toList()
        for (k in keys) {
            sendKeyUp(k)
        }
        heldKeyEvents.clear()
    }

    private fun buildMetaState(m: Modifiers): Int {
        var meta = 0
        if (m.ctrl) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (m.alt) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (m.shift) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (m.meta) meta = meta or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        return meta
    }
}
