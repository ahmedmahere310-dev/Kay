package com.example.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.roundToInt

class PointerOverlayManager(private val context: Context) {

    companion object {
        private const val TAG = "PointerOverlay"
        private const val TIP_OFFSET_DP = 4f
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val metricsScratch = DisplayMetrics()
    private val locationScratch = IntArray(2)

    @Volatile
    var screenWidth = 1080f
        private set
    @Volatile
    var screenHeight = 2400f
        private set

    @Volatile
    var cursorX = 540f
        private set
    @Volatile
    var cursorY = 1200f
        private set

    // Measured WindowManager shift (0 on standard AOSP with FLAG_LAYOUT_IN_SCREEN; non-zero if OEM offsets overlays)
    @Volatile
    private var windowShiftX = 0f
    @Volatile
    private var windowShiftY = 0f

    private var cursorView: View? = null
    @Volatile
    var isOverlayAttached = false
        private set

    private var isClickAnimating = false
    private var lastPermissionCheckTime = 0L
    private var lastMetricsCheckTime = 0L
    private var lastMoveLayoutTime = 0L

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            updateScreenDimensions()
            repositionViewToCursor()
            scheduleShiftCalibration()
        }
    }

    init {
        updateScreenDimensions(forceCenter = true)
        try {
            displayManager.registerDisplayListener(displayListener, mainHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register DisplayListener", e)
        }
    }

    fun destroy() {
        try {
            displayManager.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {}
        hideOverlay()
    }

    fun updateScreenDimensions(forceCenter: Boolean = false) {
        try {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metricsScratch)
            val w = metricsScratch.widthPixels.toFloat()
            val h = metricsScratch.heightPixels.toFloat()
            if (w > 0f && h > 0f) {
                val orientationChanged = (w != screenWidth || h != screenHeight)
                screenWidth = w
                screenHeight = h
                if (forceCenter || cursorX <= 0f || cursorY <= 0f) {
                    cursorX = (w / 2f).coerceIn(1f, (w - 2f).coerceAtLeast(1f))
                    cursorY = (h / 2f).coerceIn(1f, (h - 2f).coerceAtLeast(1f))
                } else if (orientationChanged) {
                    cursorX = cursorX.coerceIn(1f, (w - 2f).coerceAtLeast(1f))
                    cursorY = cursorY.coerceIn(1f, (h - 2f).coerceAtLeast(1f))
                    windowShiftX = 0f
                    windowShiftY = 0f
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get display metrics", e)
        }
    }

    fun hasOverlayPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    private fun tipOffsetPx(): Float {
        return TIP_OFFSET_DP * context.resources.displayMetrics.density
    }

    /**
     * Returns the exact screen-space coordinate under the visible cyan arrow tip,
     * accounting for any OEM WindowManager overlay offset.
     */
    fun getDispatchCoordinates(): Pair<Float, Float> {
        val maxX = (screenWidth - 2f).coerceAtLeast(1f)
        val maxY = (screenHeight - 2f).coerceAtLeast(1f)
        val x = (cursorX + windowShiftX).coerceIn(1f, maxX)
        val y = (cursorY + windowShiftY).coerceIn(1f, maxY)
        return Pair(x, y)
    }

    private fun scheduleShiftCalibration() {
        mainHandler.postDelayed({
            val view = cursorView ?: return@postDelayed
            val params = view.layoutParams as? WindowManager.LayoutParams ?: return@postDelayed
            if (System.currentTimeMillis() - lastMoveLayoutTime < 120L) return@postDelayed
            try {
                if (!view.isAttachedToWindow) return@postDelayed
                view.getLocationOnScreen(locationScratch)
                val shiftX = (locationScratch[0] - params.x).toFloat()
                val shiftY = (locationScratch[1] - params.y).toFloat()
                // Sanity clamp in case of multi-display quirks
                windowShiftX = if (kotlin.math.abs(shiftX) <= 220f) shiftX else 0f
                windowShiftY = if (kotlin.math.abs(shiftY) <= 220f) shiftY else 0f
            } catch (_: Exception) {}
        }, 180L)
    }

    private fun repositionViewToCursor() {
        if (!isOverlayAttached || cursorView == null) return
        val tipOffset = tipOffsetPx()
        val targetX = (cursorX - tipOffset).roundToInt()
        val targetY = (cursorY - tipOffset).roundToInt()
        mainHandler.post {
            try {
                val view = cursorView ?: return@post
                val params = view.layoutParams as? WindowManager.LayoutParams ?: return@post
                params.x = targetX
                params.y = targetY
                lastMoveLayoutTime = System.currentTimeMillis()
                windowManager.updateViewLayout(view, params)
            } catch (_: Exception) {}
        }
    }

    fun showOverlay() {
        if (isOverlayAttached) return

        if (!hasOverlayPermission()) {
            Log.w(TAG, "Cannot attach pointer overlay: SYSTEM_ALERT_WINDOW permission not granted")
            return
        }

        mainHandler.post {
            if (isOverlayAttached) return@post

            try {
                updateScreenDimensions()
                val density = context.resources.displayMetrics.density
                val viewSize = (48 * density).toInt()
                val tipOffset = tipOffsetPx()

                val view = object : View(context) {
                    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#00FFFF") // Vivid Electric Cyan
                        style = Paint.Style.FILL
                        setShadowLayer(10f, 2f, 4f, Color.parseColor("#90000000"))
                    }

                    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#000000")
                        style = Paint.Style.STROKE
                        strokeWidth = 2.5f * density
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                    }

                    private val innerAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#FFFFFF")
                        style = Paint.Style.FILL
                    }

                    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#CC00FFFF")
                        style = Paint.Style.STROKE
                        strokeWidth = 3f * density
                    }

                    override fun onDraw(canvas: Canvas) {
                        super.onDraw(canvas)
                        val s = density

                        // Arrow pointer path with tip at (4*s, 4*s)
                        val path = Path().apply {
                            moveTo(4f * s, 4f * s)
                            lineTo(4f * s, 26f * s)
                            lineTo(9.5f * s, 20.5f * s)
                            lineTo(15.5f * s, 32f * s)
                            lineTo(19.5f * s, 30f * s)
                            lineTo(13.5f * s, 18.5f * s)
                            lineTo(21f * s, 18.5f * s)
                            close()
                        }

                        canvas.drawPath(path, outlinePaint)
                        canvas.drawPath(path, fillPaint)

                        val innerPath = Path().apply {
                            moveTo(6f * s, 7f * s)
                            lineTo(6f * s, 18f * s)
                            lineTo(10f * s, 15f * s)
                            lineTo(13f * s, 21f * s)
                            close()
                        }
                        canvas.drawPath(innerPath, innerAccentPaint)

                        if (isClickAnimating) {
                            canvas.drawCircle(4f * s, 4f * s, 14f * s, ripplePaint)
                        }
                    }
                }

                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                @Suppress("DEPRECATION")
                val params = WindowManager.LayoutParams(
                    viewSize,
                    viewSize,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = (cursorX - tipOffset).roundToInt()
                    y = (cursorY - tipOffset).roundToInt()
                }

                windowManager.addView(view, params)
                cursorView = view
                isOverlayAttached = true
                lastMoveLayoutTime = System.currentTimeMillis()
                scheduleShiftCalibration()
                Log.i(TAG, "Pointer overlay attached at (${cursorX.toInt()}, ${cursorY.toInt()}) for ${screenWidth.toInt()}x${screenHeight.toInt()}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to attach cursor overlay to WindowManager", e)
                isOverlayAttached = false
            }
        }
    }

    fun hideOverlay() {
        if (!isOverlayAttached) return
        mainHandler.post {
            try {
                cursorView?.let { windowManager.removeView(it) }
                cursorView = null
                isOverlayAttached = false
                Log.i(TAG, "Pointer overlay removed from WindowManager")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to remove cursor overlay", e)
            }
        }
    }

    fun moveBy(dx: Float, dy: Float, sensitivity: Float = 1.0f) {
        val now = System.currentTimeMillis()
        if (now - lastMetricsCheckTime > 300L) {
            lastMetricsCheckTime = now
            updateScreenDimensions()
        }

        val maxX = (screenWidth - 2f).coerceAtLeast(1f)
        val maxY = (screenHeight - 2f).coerceAtLeast(1f)
        cursorX = (cursorX + dx * sensitivity).coerceIn(1f, maxX)
        cursorY = (cursorY + dy * sensitivity).coerceIn(1f, maxY)

        if (!isOverlayAttached) {
            if (now - lastPermissionCheckTime > 2000L) {
                lastPermissionCheckTime = now
                if (hasOverlayPermission()) {
                    showOverlay()
                    return
                }
            }
        }

        if (isOverlayAttached && cursorView != null) {
            val targetX = (cursorX - tipOffsetPx()).roundToInt()
            val targetY = (cursorY - tipOffsetPx()).roundToInt()
            mainHandler.post {
                try {
                    val view = cursorView ?: return@post
                    val params = view.layoutParams as? WindowManager.LayoutParams ?: return@post
                    params.x = targetX
                    params.y = targetY
                    lastMoveLayoutTime = System.currentTimeMillis()
                    windowManager.updateViewLayout(view, params)
                } catch (_: Exception) {
                    // Ignored during rapid movements
                }
            }
        }
    }

    fun triggerClickAnimation() {
        if (!isOverlayAttached || cursorView == null) return
        mainHandler.post {
            isClickAnimating = true
            cursorView?.invalidate()
            mainHandler.postDelayed({
                isClickAnimating = false
                cursorView?.invalidate()
            }, 150L)
        }
    }
}
