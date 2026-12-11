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
    private var isOverlayAttached = false
    private var isClickAnimating = false

    init {
        updateScreenDimensions()
    }

    fun updateScreenDimensions() {
        try {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            screenWidth = metrics.widthPixels.toFloat()
            screenHeight = metrics.heightPixels.toFloat()
            cursorX = screenWidth / 2f
            cursorY = screenHeight / 2f
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get display metrics", e)
        }
    }

    fun showOverlay() {
        if (isOverlayAttached) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Cannot show overlay: SYSTEM_ALERT_WINDOW permission missing")
            return
        }

        mainHandler.post {
            try {
                updateScreenDimensions()
                val cursorSize = 64

                val view = object : View(context) {
                    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#4DEEEA")
                        style = Paint.Style.FILL
                        setShadowLayer(8f, 2f, 4f, Color.parseColor("#80000000"))
                    }
                    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#0E1626")
                        style = Paint.Style.STROKE
                        strokeWidth = 3f
                    }
                    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#804DEEEA")
                        style = Paint.Style.STROKE
                        strokeWidth = 4f
                    }

                    override fun onDraw(canvas: Canvas) {
                        super.onDraw(canvas)
                        // Draw cursor arrow pointer
                        val path = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(0f, 36f)
                            lineTo(10f, 26f)
                            lineTo(22f, 42f)
                            lineTo(28f, 38f)
                            lineTo(16f, 22f)
                            lineTo(28f, 22f)
                            close()
                        }
                        canvas.drawPath(path, pointerPaint)
                        canvas.drawPath(path, strokePaint)

                        if (isClickAnimating) {
                            canvas.drawCircle(4f, 4f, 18f, ripplePaint)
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
                    cursorSize,
                    cursorSize,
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
            } catch (e: Exception) {
                Log.e(TAG, "Failed to attach cursor overlay", e)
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
            } catch (e: Exception) {
                Log.e(TAG, "Failed to remove cursor overlay", e)
            }
        }
    }

    fun moveBy(dx: Float, dy: Float, sensitivity: Float = 1.0f) {
        cursorX = (cursorX + dx * sensitivity).coerceIn(0f, screenWidth)
        cursorY = (cursorY + dy * sensitivity).coerceIn(0f, screenHeight)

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
                    // Ignored during rapid updates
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
            }, 120L)
        }
    }
}
