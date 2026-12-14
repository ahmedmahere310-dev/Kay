package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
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

    private fun clampPoint(x: Float, y: Float): Pair<Float, Float> {
        return try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            val maxX = (metrics.widthPixels - 2f).coerceAtLeast(2f)
            val maxY = (metrics.heightPixels - 2f).coerceAtLeast(2f)
            Pair(x.coerceIn(1f, maxX), y.coerceIn(1f, maxY))
        } catch (_: Throwable) {
            Pair(x.coerceAtLeast(1f), y.coerceAtLeast(1f))
        }
    }

    fun dispatchTap(x: Float, y: Float, callback: ((Boolean) -> Unit)? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            callback?.invoke(false)
            return
        }

        mainHandler.post {
            try {
                val (cx, cy) = clampPoint(x, y)
                val path = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx + 0.5f, cy + 0.5f)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0, 55L)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()

                val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        callback?.invoke(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        Log.w(TAG, "Tap gesture cancelled at ($cx, $cy)")
                        callback?.invoke(false)
                    }
                }, null)
                if (!dispatched) {
                    callback?.invoke(false)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to dispatch tap at ($x, $y)", e)
                callback?.invoke(false)
            }
        }
    }

    fun dispatchDoubleTap(x: Float, y: Float) {
        dispatchTap(x, y) { ok ->
            if (ok) {
                mainHandler.postDelayed({
                    dispatchTap(x, y)
                }, 110L)
            }
        }
    }

    fun dispatchLongPress(x: Float, y: Float, durationMs: Long = 550L) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return

        mainHandler.post {
            try {
                val (cx, cy) = clampPoint(x, y)
                val path = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx + 0.5f, cy + 0.5f)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(450L))
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(gesture, null, null)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to dispatch long press at ($x, $y)", e)
            }
        }
    }

    fun dispatchDrag(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 280L) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return

        mainHandler.post {
            try {
                val (sx, sy) = clampPoint(startX, startY)
                val (ex, ey) = clampPoint(endX, endY)
                val path = Path().apply {
                    moveTo(sx, sy)
                    lineTo(ex, ey)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(100L))
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(gesture, null, null)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to dispatch drag", e)
            }
        }
    }

    fun dispatchScroll(originX: Float, originY: Float, deltaX: Float, deltaY: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return

        mainHandler.post {
            try {
                val (sx, sy) = clampPoint(originX, originY)
                val (ex, ey) = clampPoint(sx - deltaX, sy - deltaY)
                if (kotlin.math.hypot(ex - sx, ey - sy) < 2f) return@post
                val path = Path().apply {
                    moveTo(sx, sy)
                    lineTo(ex, ey)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0, 150L)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(gesture, null, null)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to dispatch scroll", e)
            }
        }
    }

    fun performGlobal(action: Int): Boolean {
        return try {
            performGlobalAction(action)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to perform global action: $action", e)
            false
        }
    }

    private fun findEditableFocusedNode(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) {
            focused.refresh()
            if (focused.isEditable) return focused
        }
        return findFirstEditableNode(root, preferFocused = true)
            ?: findFirstEditableNode(root, preferFocused = false)
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo?, preferFocused: Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && (!preferFocused || node.isFocused)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findFirstEditableNode(node.getChild(i), preferFocused)
            if (found != null) return found
        }
        return null
    }

    private fun getActualCurrentText(node: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText) {
            return ""
        }
        return node.text?.toString() ?: ""
    }

    fun injectTextIntoFocused(text: String): Boolean {
        return try {
            val focused = findEditableFocusedNode() ?: return false
            val currentText = getActualCurrentText(focused)
            val selStart = focused.textSelectionStart
            val selEnd = focused.textSelectionEnd

            val newText: String
            val newCursorPos: Int

            if (selStart in 0..currentText.length && selEnd in selStart..currentText.length) {
                newText = currentText.substring(0, selStart) + text + currentText.substring(selEnd)
                newCursorPos = selStart + text.length
            } else {
                newText = currentText + text
                newCursorPos = newText.length
            }

            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }
            val success = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            if (success) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursorPos)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursorPos)
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            }
            success
        } catch (e: Exception) {
            Log.e(TAG, "Failed to inject text into focused node", e)
            false
        }
    }

    fun deleteCharInFocused(): Boolean {
        return try {
            val focused = findEditableFocusedNode() ?: return false
            val currentText = getActualCurrentText(focused)
            if (currentText.isEmpty()) return true

            val selStart = focused.textSelectionStart
            val selEnd = focused.textSelectionEnd

            val newText: String
            val newCursorPos: Int

            if (selStart in 0..currentText.length && selEnd in selStart..currentText.length) {
                if (selEnd > selStart) {
                    newText = currentText.removeRange(selStart, selEnd)
                    newCursorPos = selStart
                } else if (selStart > 0) {
                    newText = currentText.removeRange(selStart - 1, selStart)
                    newCursorPos = selStart - 1
                } else {
                    return true
                }
            } else {
                newText = currentText.dropLast(1)
                newCursorPos = newText.length
            }

            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }
            val success = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            if (success) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursorPos)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursorPos)
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            }
            success
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete character in focused node", e)
            false
        }
    }

    fun sendEnterInFocused(): Boolean {
        return try {
            val focused = findEditableFocusedNode() ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val imeEnterSupported = focused.actionList.any {
                    it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                }
                if (imeEnterSupported && focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                    return true
                }
            }
            injectTextIntoFocused("\n")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send enter in focused node", e)
            false
        }
    }
}
