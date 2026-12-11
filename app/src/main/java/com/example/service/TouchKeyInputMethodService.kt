package com.example.service

import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView

class TouchKeyInputMethodService : InputMethodService() {

    companion object {
        private const val TAG = "TouchKeyIME"
        @Volatile
        var instance: TouchKeyInputMethodService? = null
            private set
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.i(TAG, "TouchKey IME Service Created")
    }

    override fun onCreateInputView(): View {
        // Render a sleek, minimal status banner view when the keyboard is summoned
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
            text = "TOUCHKEY WIRELESS IME"
            setTextColor(Color.parseColor("#4DEEEA"))
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(this).apply {
            text = "Receiving wireless keystrokes & text input from browser client"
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
        if (instance == this) {
            instance = null
        }
        super.onDestroy()
        Log.i(TAG, "TouchKey IME Service Destroyed")
    }

    /**
     * Commits text string into currently focused text field.
     */
    fun commitText(text: String): Boolean {
        return try {
            mainHandler.post {
                val ic = currentInputConnection
                ic?.commitText(text, 1)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to commit text: $text", e)
            false
        }
    }

    /**
     * Sends backspace to delete the character before the cursor.
     */
    fun sendBackspace(): Boolean {
        return try {
            mainHandler.post {
                val ic = currentInputConnection
                ic?.deleteSurroundingText(1, 0)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send backspace", e)
            false
        }
    }

    /**
     * Sends Enter or performs default IME editor action (Submit, Search, Done).
     */
    fun sendEnter(): Boolean {
        return try {
            mainHandler.post {
                val ic = currentInputConnection
                val editorInfo = currentInputEditorInfo
                if (editorInfo != null && (editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_NONE) {
                    val action = editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
                    ic?.performEditorAction(action)
                } else {
                    ic?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send enter", e)
            false
        }
    }

    /**
     * Dispatches key down and key up via InputConnection.
     */
    fun sendKeyCode(keyCode: Int): Boolean {
        return try {
            mainHandler.post {
                val ic = currentInputConnection
                ic?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                ic?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send key code $keyCode", e)
            false
        }
    }
}
