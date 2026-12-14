package com.example.service

import android.content.Context
import android.content.Intent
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
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.server.Modifiers
import java.util.concurrent.ConcurrentHashMap

class TouchKeyInputMethodService : InputMethodService() {

    companion object {
        private const val TAG = "TouchKeyIME"
        private const val IME_KEY_FLAGS =
            KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE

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

    /**
     * When a wireless TouchKey client is connected, hide the on-screen soft keyboard
     * just like an attached physical hardware keyboard so it doesn't cover simulators/games.
     */
    override fun onEvaluateInputViewShown(): Boolean {
        val clientsConnected = TouchKeyServerService.instance
            ?.connectedClients
            ?.value
            ?.isNotEmpty() == true
        if (clientsConnected) {
            return false
        }
        return super.onEvaluateInputViewShown()
    }

    override fun onCreateInputView(): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12161F"))
            setPadding(24, 16, 24, 16)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val title = TextView(this).apply {
            text = "TOUCHKEY WIRELESS KEYBOARD"
            setTextColor(Color.parseColor("#4DEEEA"))
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(this).apply {
            text = "Connect from browser to hide this bar, or switch back to tablet keyboard:"
            setTextColor(Color.parseColor("#A0AEC0"))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 10)
        }

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val switchBtn = Button(this).apply {
            text = "Switch Keyboard / تغيير اللغة"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#090C12"))
            setBackgroundColor(Color.parseColor("#4DEEEA"))
            setPadding(24, 10, 24, 10)
            setOnClickListener {
                try {
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showInputMethodPicker()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to open input method picker", e)
                }
            }
        }

        val openAppBtn = Button(this).apply {
            text = "Open TouchKey"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(24, 10, 24, 10)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = 16
            }
            layoutParams = lp
            setOnClickListener {
                try {
                    val intent = Intent(this@TouchKeyInputMethodService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to open MainActivity", e)
                }
            }
        }

        actionsRow.addView(switchBtn)
        actionsRow.addView(openAppBtn)

        layout.addView(title)
        layout.addView(subtitle)
        layout.addView(actionsRow)
        return layout
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        instance = this
        val clientsConnected = TouchKeyServerService.instance
            ?.connectedClients
            ?.value
            ?.isNotEmpty() == true
        if (clientsConnected) {
            try {
                requestHideSelf(0)
            } catch (_: Throwable) {}
        }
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
                    IME_KEY_FLAGS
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
                    IME_KEY_FLAGS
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
            val now = SystemClock.uptimeMillis()
            mainHandler.post {
                val ic = currentInputConnection ?: return@post
                val sentDown = ic.sendKeyEvent(
                    KeyEvent(
                        now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL,
                        0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, IME_KEY_FLAGS
                    )
                )
                ic.sendKeyEvent(
                    KeyEvent(
                        now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL,
                        0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, IME_KEY_FLAGS
                    )
                )
                if (!sentDown) {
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
                ic.sendKeyEvent(
                    KeyEvent(
                        now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER,
                        0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, IME_KEY_FLAGS
                    )
                )
                ic.sendKeyEvent(
                    KeyEvent(
                        now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER,
                        0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, IME_KEY_FLAGS
                    )
                )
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
