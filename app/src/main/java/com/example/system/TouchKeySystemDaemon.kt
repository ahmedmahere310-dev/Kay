package com.example.system

import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.lang.reflect.Method
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Standalone privileged daemon launched via `app_process` under UID 0 (Root) or UID 2000 (ADB Shell).
 * Injects authentic OS-level MotionEvent (SOURCE_MOUSE) and KeyEvent (SOURCE_KEYBOARD) directly into
 * Android's InputManager, driving the native Android system mouse cursor and hardware keyboard stream.
 *
 * Strictly binds to 127.0.0.1 (loopback only) and accepts only structured input commands.
 */
object TouchKeySystemDaemon {

    const val PORT = 28989

    private var injectMethod: Method? = null
    private var inputManagerTarget: Any? = null

    private var screenWidth = 1080f
    private var screenHeight = 2400f
    private var cursorX = 540f
    private var cursorY = 1200f

    private var heldButtonMask = 0
    private var buttonDownTime = 0L
    private val heldKeysDownTime = ConcurrentHashMap<Int, Long>()

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()
        } catch (_: Throwable) {
            try {
                Looper.prepare()
            } catch (_: Throwable) {}
        }

        if (!initInputInjector()) {
            System.err.println("TouchKeySystemDaemon: Failed to bind InputManager.")
            return
        }

        val uid = android.os.Process.myUid()
        println("TouchKeySystemDaemon started on 127.0.0.1:$PORT (uid=$uid)")

        val serverSocket = ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1"))
        serverSocket.reuseAddress = true

        while (true) {
            try {
                val client = serverSocket.accept()
                client.tcpNoDelay = true
                handleClient(client, uid)
            } catch (e: Throwable) {
                System.err.println("Accept error: ${e.message}")
            }
        }
    }

    private fun initInputInjector(): Boolean {
        // Path 1: Android 14+ InputManagerGlobal.getInstance()
        try {
            val imgClass = Class.forName("android.hardware.input.InputManagerGlobal")
            val getInstance = imgClass.getMethod("getInstance")
            val instance = getInstance.invoke(null)
            val method = imgClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            inputManagerTarget = instance
            injectMethod = method
            return true
        } catch (_: Throwable) {}

        // Path 2: IInputManager.Stub.asInterface(ServiceManager.getService("input")) (API 24-36)
        try {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getMethod("getService", String::class.java)
            val binder = getService.invoke(null, "input") as? IBinder ?: return false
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
        } catch (t: Throwable) {
            System.err.println("IInputManager init failed: ${t.message}")
        }

        // Path 3: Legacy InputManager.getInstance()
        return try {
            val imClass = Class.forName("android.hardware.input.InputManager")
            val getInstance = imClass.getMethod("getInstance")
            val instance = getInstance.invoke(null)
            val method = imClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            inputManagerTarget = instance
            injectMethod = method
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun inject(event: InputEvent): Boolean {
        val target = inputManagerTarget ?: return false
        val method = injectMethod ?: return false
        return try {
            val result = method.invoke(target, event, 0 /* INJECT_INPUT_EVENT_MODE_ASYNC */)
            (result as? Boolean) ?: true
        } catch (t: Throwable) {
            System.err.println("injectInputEvent error: ${t.message}")
            false
        }
    }

    private fun handleClient(socket: Socket, uid: Int) {
        Thread {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = PrintWriter(socket.getOutputStream(), true)

                val mode = if (uid == 0) "ROOT" else if (uid == 2000) "ADB_SHELL" else "UID_$uid"
                writer.println("READY $mode")

                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val cmd = line?.trim() ?: continue
                    if (cmd.isEmpty()) continue
                    if (cmd == "PING") {
                        writer.println("PONG $mode")
                        continue
                    }
                    processCommand(cmd)
                }
            } catch (_: Throwable) {
            } finally {
                releaseAll()
                try {
                    socket.close()
                } catch (_: Throwable) {}
            }
        }.start()
    }

    private fun processCommand(cmd: String) {
        val parts = cmd.split(" ")
        when (parts[0]) {
            "SCREEN" -> {
                if (parts.size >= 3) {
                    val w = parts[1].toFloatOrNull() ?: return
                    val h = parts[2].toFloatOrNull() ?: return
                    if (w > 100f && h > 100f) {
                        screenWidth = w
                        screenHeight = h
                        cursorX = cursorX.coerceIn(0f, screenWidth - 1f)
                        cursorY = cursorY.coerceIn(0f, screenHeight - 1f)
                    }
                }
            }
            "MOVE" -> {
                if (parts.size >= 3) {
                    val dx = parts[1].toFloatOrNull() ?: return
                    val dy = parts[2].toFloatOrNull() ?: return
                    cursorX = (cursorX + dx).coerceIn(0f, screenWidth - 1f)
                    cursorY = (cursorY + dy).coerceIn(0f, screenHeight - 1f)
                    dispatchMouseMove()
                }
            }
            "MOVETO" -> {
                if (parts.size >= 3) {
                    val x = parts[1].toFloatOrNull() ?: return
                    val y = parts[2].toFloatOrNull() ?: return
                    cursorX = x.coerceIn(0f, screenWidth - 1f)
                    cursorY = y.coerceIn(0f, screenHeight - 1f)
                    dispatchMouseMove()
                }
            }
            "MBTN" -> {
                // MBTN <left|right|middle> <down|up|click|double>
                if (parts.size >= 3) {
                    val mask = when (parts[1]) {
                        "right" -> MotionEvent.BUTTON_SECONDARY
                        "middle" -> MotionEvent.BUTTON_TERTIARY
                        else -> MotionEvent.BUTTON_PRIMARY
                    }
                    when (parts[2]) {
                        "down" -> dispatchMouseButtonDown(mask)
                        "up" -> dispatchMouseButtonUp(mask)
                        "click" -> {
                            dispatchMouseButtonDown(mask)
                            dispatchMouseButtonUp(mask)
                        }
                        "double" -> {
                            dispatchMouseButtonDown(mask)
                            dispatchMouseButtonUp(mask)
                            Thread.sleep(60)
                            dispatchMouseButtonDown(mask)
                            dispatchMouseButtonUp(mask)
                        }
                    }
                }
            }
            "SCROLL" -> {
                if (parts.size >= 3) {
                    val dx = parts[1].toFloatOrNull() ?: 0f
                    val dy = parts[2].toFloatOrNull() ?: 0f
                    dispatchMouseScroll(dx, dy)
                }
            }
            "KEY" -> {
                // KEY <down|up> <keyCode> <metaState>
                if (parts.size >= 4) {
                    val action = if (parts[1] == "down") KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                    val keyCode = parts[2].toIntOrNull() ?: return
                    val metaState = parts[3].toIntOrNull() ?: 0
                    dispatchKey(action, keyCode, metaState)
                }
            }
            "KEYTAP" -> {
                // KEYTAP <keyCode> <metaState>
                if (parts.size >= 3) {
                    val keyCode = parts[1].toIntOrNull() ?: return
                    val metaState = parts[2].toIntOrNull() ?: 0
                    dispatchKey(KeyEvent.ACTION_DOWN, keyCode, metaState)
                    dispatchKey(KeyEvent.ACTION_UP, keyCode, metaState)
                }
            }
            "TEXT" -> {
                val text = cmd.removePrefix("TEXT ")
                dispatchAsciiText(text)
            }
            "RELEASE_ALL" -> releaseAll()
        }
    }

    private fun dispatchMouseMove() {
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

    private fun dispatchMouseButtonDown(buttonMask: Int) {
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
    }

    private fun dispatchMouseButtonUp(buttonMask: Int) {
        val now = SystemClock.uptimeMillis()
        heldButtonMask = heldButtonMask and buttonMask.inv()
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

            // Return to hover state so system mouse pointer remains visible at current coordinates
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

    private fun dispatchMouseScroll(dx: Float, dy: Float) {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_MOUSE
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = cursorX
                y = cursorY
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
            0,
            0,
            InputDevice.SOURCE_MOUSE,
            0
        )
        inject(event)
        event.recycle()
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
            0,
            0,
            InputDevice.SOURCE_MOUSE,
            0
        )
    }

    private fun dispatchKey(action: Int, keyCode: Int, metaState: Int) {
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

    private fun dispatchAsciiText(text: String) {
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

    private fun releaseAll() {
        if (heldButtonMask != 0) {
            dispatchMouseButtonUp(heldButtonMask)
        }
        val keys = heldKeysDownTime.keys.toList()
        for (k in keys) {
            dispatchKey(KeyEvent.ACTION_UP, k, 0)
        }
        heldKeysDownTime.clear()
    }
}
