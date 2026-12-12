package com.example.input

import android.content.Context
import android.util.DisplayMetrics
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import com.example.server.Modifiers
import com.example.system.TouchKeySystemDaemon
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Connects to TouchKeySystemDaemon on 127.0.0.1:28989.
 * When active (via Root or ADB / Wireless Debugging), drives Android's native system mouse cursor
 * and hardware keyboard events directly—acting identically to a physical USB cable mouse & keyboard.
 */
class SystemDriverClient(private val context: Context) {

    companion object {
        private const val TAG = "SystemDriverClient"
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val connecting = AtomicBoolean(false)

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var writer: PrintWriter? = null

    @Volatile
    var isConnected: Boolean = false
        private set

    @Volatile
    var driverMode: String = "NONE" // "ROOT", "ADB_SHELL", or "NONE"
        private set

    init {
        connectAsync()
    }

    fun getAdbActivationCommand(): String {
        val apkPath = try {
            context.packageCodePath
        } catch (_: Exception) {
            "$(pm path ${context.packageName} | cut -d: -f2)"
        }
        return "adb shell \"CLASSPATH=$apkPath nohup app_process / com.example.system.TouchKeySystemDaemon >/dev/null 2>&1 &\""
    }

    fun getLocalShellActivationCommand(): String {
        val apkPath = try {
            context.packageCodePath
        } catch (_: Exception) {
            "$(pm path ${context.packageName} | cut -d: -f2)"
        }
        return "CLASSPATH=$apkPath nohup app_process / com.example.system.TouchKeySystemDaemon >/dev/null 2>&1 &"
    }

    fun connectAsync(onResult: ((Boolean, String) -> Unit)? = null) {
        if (connecting.getAndSet(true)) return
        executor.execute {
            try {
                if (tryConnectSocket()) {
                    onResult?.invoke(true, driverMode)
                    return@execute
                }
                onResult?.invoke(false, "NONE")
            } finally {
                connecting.set(false)
            }
        }
    }

    fun tryRootAutoStart(onResult: ((Boolean, String) -> Unit)? = null) {
        executor.execute {
            if (tryConnectSocket()) {
                onResult?.invoke(true, driverMode)
                return@execute
            }

            try {
                val apkPath = context.packageCodePath
                val launchCmd = "CLASSPATH=$apkPath nohup app_process / com.example.system.TouchKeySystemDaemon >/dev/null 2>&1 &\n"
                val proc = ProcessBuilder("su").start()
                proc.outputStream.write(launchCmd.toByteArray())
                proc.outputStream.write("exit\n".toByteArray())
                proc.outputStream.flush()
                proc.waitFor()
                Thread.sleep(350)

                val ok = tryConnectSocket()
                onResult?.invoke(ok, driverMode)
            } catch (e: Exception) {
                Log.w(TAG, "Root auto-start unavailable: ${e.message}")
                onResult?.invoke(false, "NONE")
            }
        }
    }

    private fun tryConnectSocket(): Boolean {
        return try {
            closeSocketOnly()
            val s = Socket()
            s.connect(InetSocketAddress("127.0.0.1", TouchKeySystemDaemon.PORT), 500)
            s.tcpNoDelay = true
            s.soTimeout = 1000

            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val w = PrintWriter(s.getOutputStream(), true)

            val greeting = reader.readLine() ?: ""
            if (greeting.startsWith("READY")) {
                s.soTimeout = 0
                socket = s
                writer = w
                isConnected = true
                driverMode = greeting.removePrefix("READY").trim().ifBlank { "SYSTEM" }
                sendScreenDimensionsInternal()
                Log.i(TAG, "Connected to TouchKeySystemDaemon in mode: $driverMode")
                true
            } else {
                s.close()
                false
            }
        } catch (_: Exception) {
            isConnected = false
            driverMode = "NONE"
            false
        }
    }

    private fun sendScreenDimensionsInternal() {
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                writer?.println("SCREEN ${metrics.widthPixels} ${metrics.heightPixels}")
            }
        } catch (_: Exception) {}
    }

    fun sendMouseMove(dx: Float, dy: Float) {
        enqueue("MOVE $dx $dy")
    }

    fun sendMouseClick(button: String, action: String) {
        enqueue("MBTN $button $action")
    }

    fun sendMouseScroll(dx: Float, dy: Float) {
        enqueue("SCROLL $dx $dy")
    }

    fun sendKey(isDown: Boolean, keyCode: Int, modifiers: Modifiers) {
        val dir = if (isDown) "down" else "up"
        val meta = buildMetaState(modifiers)
        enqueue("KEY $dir $keyCode $meta")
    }

    fun sendAsciiText(text: String) {
        enqueue("TEXT $text")
    }

    fun releaseAll() {
        enqueue("RELEASE_ALL")
    }

    private fun enqueue(line: String) {
        if (!isConnected) return
        executor.execute {
            try {
                val w = writer
                if (w == null || w.checkError()) {
                    handleBrokenPipe()
                } else {
                    w.println(line)
                }
            } catch (e: Exception) {
                handleBrokenPipe()
            }
        }
    }

    private fun handleBrokenPipe() {
        closeSocketOnly()
        isConnected = false
        driverMode = "NONE"
    }

    private fun closeSocketOnly() {
        try {
            writer?.close()
        } catch (_: Exception) {}
        writer = null
        try {
            socket?.close()
        } catch (_: Exception) {}
        socket = null
    }

    private fun buildMetaState(m: Modifiers): Int {
        var meta = 0
        if (m.ctrl) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (m.alt) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (m.shift) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (m.meta) meta = meta or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        return meta
    }

    fun close() {
        handleBrokenPipe()
    }
}
