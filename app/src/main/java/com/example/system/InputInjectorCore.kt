package com.example.system

import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared privileged InputManager injection core used by both:
 * 1) ShizukuInputUserService (via Shizuku UserService AIDL binder, uid=2000 or uid=0)
 * 2) TouchKeySystemDaemon (via standalone app_process under Root or PC ADB shell)
 *
 * Injects authentic MotionEvent (SOURCE_MOUSE) and KeyEvent (SOURCE_KEYBOARD) events into
 * Android's InputManager across API 24–36.
 */
class InputInjectorCore {

    @Volatile
    private var injectMethod: Method? = null

    @Volatile
    private var inputManagerTarget: Any? = null

    @Volatile
    private var setActionButtonMethod: Method? = null

    @Volatile
    var screenWidth: Float = 1080f
        private set

    @Volatile
    var screenHeight: Float = 2400f
        private set

    @Volatile
    var cursorX: Float = 540f
        private set

    @Volatile
    var cursorY: Float = 1200f
        private set

    private var heldButtonMask = 0
    private var buttonDownTime = 0L
    private val heldKeysDownTime = ConcurrentHashMap<Int, Long>()
    private val mouseLock = Any()

    fun init(): Boolean {
        if (injectMethod != null && inputManagerTarget != null) return true

        try {
            setActionButtonMethod = MotionEvent::class.java.getMethod(
                "setActionButton",
                Int::class.javaPrimitiveType
            )
        } catch (_: Throwable) {
            setActionButtonMethod = null
        }

        // Path 1: Android 14+ InputManagerGlobal.getInstance()
        try {
            val imgClass = Class.forName("android.hardware.input.InputManagerGlobal")
            val getInstance = imgClass.getMethod("getInstance")
            val instance = getInstance.invoke(null)
            val method = imgClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            inputManagerTarget = instance
            injectMethod = method
            return true
        } catch (_: Throwable) {}

        // Path 2: IInputManager.Stub.asInterface(ServiceManager.getService("input")) (API 24-36)
        try {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getMethod("getService", String::class.java)
            val binder = getService.invoke(null, "input") as? IBinder
            if (binder != null) {
                val stubClass = Class.forName("android.hardware.input.IInputManager\$Stub")
                val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
                val iInputManager = asInterface.invoke(null, binder)
                val method = iInputManager.javaClass.getMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType
                )
                inputManagerTarget = iInputManager
                injectMethod = method
                return true
            }
        } catch (t: Throwable) {
            System.err.println("InputInjectorCore IInputManager init failed: ${t.message}")
        }

        // Path 3: Legacy InputManager.getInstance() (API 24-33)
        return try {
            val imClass = Class.forName("android.hardware.input.InputManager")
            val getInstance = imClass.getMethod("getInstance")
            val instance = getInstance.invoke(null)
            val method = imClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            inputManagerTarget = instance
            injectMethod = method
            true
        } catch (t: Throwable) {
            System.err.println("InputInjectorCore InputManager init failed: ${t.message}")
            false
        }
    }

    private fun inject(event: InputEvent): Boolean {
        val target = inputManagerTarget ?: if (init()) inputManagerTarget else null
        val method = injectMethod ?: return false
        if (target == null) return false
        return try {
            val result = method.invoke(target, event, 0 /* INJECT_INPUT_EVENT_MODE_ASYNC */)
            (result as? Boolean) ?: true
        } catch (t: Throwable) {
            System.err.println("injectInputEvent error: ${t.message}")
            false
        }
    }

    fun setScreenSize(width: Float, height: Float) {
        if (width > 100f && height > 100f) {
            screenWidth = width
            screenHeight = height
            cursorX = cursorX.coerceIn(0f, screenWidth - 1f)
            cursorY = cursorY.coerceIn(0f, screenHeight - 1f)
        }
    }

    fun moveTo(x: Float, y: Float) {
        synchronized(mouseLock) {
            cursorX = x.coerceIn(0f, screenWidth - 1f)
            cursorY = y.coerceIn(0f, screenHeight - 1f)
            dispatchMouseMoveLocked()
        }
    }

    fun moveBy(dx: Float, dy: Float) {
        synchronized(mouseLock) {
            cursorX = (cursorX + dx).coerceIn(0f, screenWidth - 1f)
            cursorY = (cursorY + dy).coerceIn(0f, screenHeight - 1f)
            dispatchMouseMoveLocked()
        }
    }

    fun mouseButton(button: String, action: String, x: Float = Float.NaN, y: Float = Float.NaN) {
        synchronized(mouseLock) {
            if (!x.isNaN() && !y.isNaN()) {
                cursorX = x.coerceIn(0f, screenWidth - 1f)
                cursorY = y.coerceIn(0f, screenHeight - 1f)
            }
            val mask = when (button) {
                "right" -> MotionEvent.BUTTON_SECONDARY
                "middle" -> MotionEvent.BUTTON_TERTIARY
                else -> MotionEvent.BUTTON_PRIMARY
            }
            when (action) {
                "down" -> dispatchMouseButtonDownLocked(mask)
                "up" -> dispatchMouseButtonUpLocked(mask)
                "click" -> {
                    dispatchMouseButtonDownLocked(mask)
                    dispatchMouseButtonUpLocked(mask)
                }
                "double" -> {
                    dispatchMouseButtonDownLocked(mask)
                    dispatchMouseButtonUpLocked(mask)
                    try {
                        Thread.sleep(55)
                    } catch (_: InterruptedException) {}
                    dispatchMouseButtonDownLocked(mask)
                    dispatchMouseButtonUpLocked(mask)
                }
            }
        }
    }

    fun mouseScroll(dx: Float, dy: Float, x: Float = Float.NaN, y: Float = Float.NaN) {
        synchronized(mouseLock) {
            if (!x.isNaN() && !y.isNaN()) {
                cursorX = x.coerceIn(0f, screenWidth - 1f)
                cursorY = y.coerceIn(0f, screenHeight - 1f)
            }
            val now = SystemClock.uptimeMillis()
            val props = arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_MOUSE
                }
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = cursorX
                    this.y = cursorY
                    pressure = 0.0f
                    size = 1.0f
                    setAxisValue(MotionEvent.AXIS_VSCROLL, -dy / 20f)
                    setAxisValue(MotionEvent.AXIS_HSCROLL, dx / 20f)
                }
            )
            val event = MotionEvent.obtain(
                now,
                now,
                MotionEvent.ACTION_SCROLL,
                1,
                props,
                coords,
                0,
                heldButtonMask,
                1.0f,
                1.0f,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                InputDevice.SOURCE_MOUSE,
                0
            )
            inject(event)
            event.recycle()
        }
    }

    private fun dispatchMouseMoveLocked() {
        val now = SystemClock.uptimeMillis()
        val action = if (heldButtonMask != 0) MotionEvent.ACTION_MOVE else MotionEvent.ACTION_HOVER_MOVE
        val downTime = if (heldButtonMask != 0) buttonDownTime else now

        val event = buildMouseMotionEvent(
            downTime = downTime,
            eventTime = now,
            action = action,
            x = cursorX,
            y = cursorY,
            buttonState = heldButtonMask,
            pressure = if (heldButtonMask != 0) 1.0f else 0.0f
        )
        inject(event)
        event.recycle()
    }

    private fun dispatchMouseButtonDownLocked(buttonMask: Int) {
        val now = SystemClock.uptimeMillis()
        val wasEmpty = heldButtonMask == 0
        heldButtonMask = heldButtonMask or buttonMask
        if (wasEmpty) {
            buttonDownTime = now
            val downEvent = buildMouseMotionEvent(
                downTime = buttonDownTime,
                eventTime = now,
                action = MotionEvent.ACTION_DOWN,
                x = cursorX,
                y = cursorY,
                buttonState = heldButtonMask,
                pressure = 1.0f
            )
            inject(downEvent)
            downEvent.recycle()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && setActionButtonMethod != null) {
            val pressEvent = buildMouseMotionEvent(
                downTime = buttonDownTime,
                eventTime = now,
                action = MotionEvent.ACTION_BUTTON_PRESS,
                x = cursorX,
                y = cursorY,
                buttonState = heldButtonMask,
                pressure = 1.0f
            )
            try {
                setActionButtonMethod?.invoke(pressEvent, buttonMask)
                inject(pressEvent)
            } catch (_: Throwable) {
            } finally {
                pressEvent.recycle()
            }
        }
    }

    private fun dispatchMouseButtonUpLocked(buttonMask: Int) {
        val now = SystemClock.uptimeMillis()
        heldButtonMask = heldButtonMask and buttonMask.inv()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && setActionButtonMethod != null) {
            val releaseEvent = buildMouseMotionEvent(
                downTime = buttonDownTime,
                eventTime = now,
                action = MotionEvent.ACTION_BUTTON_RELEASE,
                x = cursorX,
                y = cursorY,
                buttonState = heldButtonMask,
                pressure = if (heldButtonMask != 0) 1.0f else 0.0f
            )
            try {
                setActionButtonMethod?.invoke(releaseEvent, buttonMask)
                inject(releaseEvent)
            } catch (_: Throwable) {
            } finally {
                releaseEvent.recycle()
            }
        }

        if (heldButtonMask == 0) {
            val upEvent = buildMouseMotionEvent(
                downTime = buttonDownTime,
                eventTime = now,
                action = MotionEvent.ACTION_UP,
                x = cursorX,
                y = cursorY,
                buttonState = 0,
                pressure = 0.0f
            )
            inject(upEvent)
            upEvent.recycle()

            val hoverEvent = buildMouseMotionEvent(
                downTime = now,
                eventTime = now,
                action = MotionEvent.ACTION_HOVER_MOVE,
                x = cursorX,
                y = cursorY,
                buttonState = 0,
                pressure = 0.0f
            )
            inject(hoverEvent)
            hoverEvent.recycle()
        }
    }

    private fun buildMouseMotionEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        buttonState: Int,
        pressure: Float
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_MOUSE
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                this.size = 1.0f
            }
        )
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            props,
            coords,
            0,
            buttonState,
            1.0f,
            1.0f,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            InputDevice.SOURCE_MOUSE,
            0
        )
    }

    fun sendKey(action: Int, keyCode: Int, metaState: Int) {
        val now = SystemClock.uptimeMillis()
        val downTime = if (action == KeyEvent.ACTION_DOWN) {
            heldKeysDownTime[keyCode] = now
            now
        } else {
            heldKeysDownTime.remove(keyCode) ?: now
        }
        val event = KeyEvent(
            downTime,
            now,
            action,
            keyCode,
            0,
            metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            KeyEvent.FLAG_FROM_SYSTEM,
            InputDevice.SOURCE_KEYBOARD
        )
        inject(event)
    }

    fun sendAsciiText(text: String) {
        val kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
        val events = kcm.getEvents(text.toCharArray()) ?: return
        val now = SystemClock.uptimeMillis()
        for (ev in events) {
            val event = KeyEvent(
                now,
                now,
                ev.action,
                ev.keyCode,
                ev.repeatCount,
                ev.metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD
            )
            inject(event)
        }
    }

    fun releaseAll() {
        synchronized(mouseLock) {
            if (heldButtonMask != 0) {
                dispatchMouseButtonUpLocked(heldButtonMask)
            }
        }
        val keys = heldKeysDownTime.keys.toList()
        for (k in keys) {
            sendKey(KeyEvent.ACTION_UP, k, 0)
        }
        heldKeysDownTime.clear()
    }
}
