package com.example.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager

class PointerOverlayManager(private val context: Context) {

    companion object {
        private const val TAG = "PointerOverlay"
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    var screenWidth = 1080f
        private set
    var screenHeight = 2400f
        private set

    var cursorX = 540f
        private set
    var cursorY = 1200f
        private set

    private var cursorView: View? = null
    var isOverlayAttached = false
        private set

    private var isClickAnimating = false
    private var lastPermissionCheckTime = 0L

    init {
        updateScreenDimensions()
    }

    fun updateScreenDimensions() {
        try {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                screenWidth = metrics.widthPixels.toFloat()
                screenHeight = metrics.heightPixels.toFloat()
                if (cursorX <= 0f || cursorY <= 0f) {
                    cursorX = screenWidth / 2f
                    cursorY = screenHeight / 2f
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
                // Size: 48dp box to comfortably house cursor and click ripple
                val viewSize = (48 * density).toInt()

                val view = object : View(context) {
                    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#00FFFF") // Vivid Electric Cyan
                        style = Paint.Style.FILL
                        setShadowLayer(10f, 2f, 4f, Color.parseColor("#90000000"))
                    }

                    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#000000") // Deep contrast outline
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

                        // Outline
                        canvas.drawPath(path, outlinePaint)
                        // Main Fill
                        canvas.drawPath(path, fillPaint)

                        // Subtle inner highlight
                        val innerPath = Path().apply {
                            moveTo(6f * s, 7f * s)
                            lineTo(6f * s, 18f * s)
                            lineTo(10f * s, 15f * s)
                            lineTo(13f * s, 21f * s)
                            close()
                        }
                        canvas.drawPath(innerPath, innerAccentPaint)

                        // Click feedback ripple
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

                val params = WindowManager.LayoutParams(
                    viewSize,
                    viewSize,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = cursorX.toInt()
                    y = cursorY.toInt()
                }

                windowManager.addView(view, params)
                cursorView = view
                isOverlayAttached = true
                Log.i(TAG, "Pointer overlay successfully attached to WindowManager at (${cursorX.toInt()}, ${cursorY.toInt()})")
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
        cursorX = (cursorX + dx * sensitivity).coerceIn(0f, screenWidth)
        cursorY = (cursorY + dy * sensitivity).coerceIn(0f, screenHeight)

        // If overlay is not attached yet, periodically check if permission is now granted and attach!
        if (!isOverlayAttached) {
            val now = System.currentTimeMillis()
            if (now - lastPermissionCheckTime > 2000L) {
                lastPermissionCheckTime = now
                if (hasOverlayPermission()) {
                    showOverlay()
                    return
                }
            }
        }

        if (isOverlayAttached && cursorView != null) {
            mainHandler.post {
                try {
                    val params = cursorView?.layoutParams as? WindowManager.LayoutParams
                    if (params != null) {
                        params.x = cursorX.toInt()
                        params.y = cursorY.toInt()
                        windowManager.updateViewLayout(cursorView, params)
                    }
                } catch (e: Exception) {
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
