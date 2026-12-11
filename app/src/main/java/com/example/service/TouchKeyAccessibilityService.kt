package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class TouchKeyAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "TouchKeyA11y"
        @Volatile
        var instance: TouchKeyAccessibilityService? = null
            private set
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "TouchKey Accessibility Service Connected & Ready for Gestures")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive listener
    }

    override fun onInterrupt() {
        Log.w(TAG, "TouchKey Accessibility Service Interrupted")
    }

    override fun onDestroy() {
        if (instance == this) {
            instance = null
        }
        super.onDestroy()
        Log.i(TAG, "TouchKey Accessibility Service Destroyed")
    }

    /**
     * Dispatches a single tap at the given screen coordinates.
     */
    fun dispatchTap(x: Float, y: Float, callback: ((Boolean) -> Unit)? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            callback?.invoke(false)
            return
        }

        try {
            val path = Path().apply {
                moveTo(x, y)
                lineTo(x + 1f, y + 1f) // Required for valid non-empty path
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, 60L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()

            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Log.d(TAG, "Tap gesture completed at (${x.toInt()}, ${y.toInt()})")
                    callback?.invoke(true)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w(TAG, "Tap gesture cancelled at (${x.toInt()}, ${y.toInt()})")
                    callback?.invoke(false)
                }
            }, null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch tap at ($x, $y)", e)
            callback?.invoke(false)
        }
    }

    /**
     * Dispatches a double-tap at the given screen coordinates.
     */
    fun dispatchDoubleTap(x: Float, y: Float) {
        dispatchTap(x, y) { success ->
            mainHandler.postDelayed({
                dispatchTap(x, y)
            }, 120L)
        }
    }

    /**
     * Dispatches a drag gesture between two screen coordinates.
     */
    fun dispatchDrag(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 300L) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return

        try {
            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(endX, endY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(100L))
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch drag", e)
        }
    }

    /**
     * Dispatches a scroll / swipe gesture.
     */
    fun dispatchScroll(originX: Float, originY: Float, deltaX: Float, deltaY: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return

        try {
            val endX = (originX - deltaX).coerceAtLeast(10f)
            val endY = (originY - deltaY).coerceAtLeast(10f)
            val path = Path().apply {
                moveTo(originX, originY)
                lineTo(endX, endY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, 150L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch scroll", e)
        }
    }

    /**
     * Executes standard Android global accessibility actions.
     */
    fun performGlobal(action: Int): Boolean {
        return try {
            performGlobalAction(action)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to perform global action: $action", e)
            false
        }
    }

    /**
     * Injects text into currently focused editable view via AccessibilityNodeInfo.
     */
    fun injectTextIntoFocused(text: String): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false

            if (focused.isEditable) {
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to inject text into focused node", e)
            false
        }
    }
}
