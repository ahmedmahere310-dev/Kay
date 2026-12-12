package com.example.input

import android.os.SystemClock
import android.util.Log
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ShellInputEngine provides direct OS-level input injection using /system/bin/input.
 * This simulates authentic hardware keyboard and mouse events (as if connected via physical USB OTG cable),
 * which is required by Windows 10 emulators (Winlator, Mobox, Termux-X11, Limbo) and games that bypass
 * standard Android software IMEs.
 */
class ShellInputEngine {

    companion object {
        private const val TAG = "ShellInputEngine"
        @Volatile
        var instance: ShellInputEngine? = null
            private set

        fun getOrCreate(): ShellInputEngine {
            return instance ?: synchronized(this) {
                instance ?: ShellInputEngine().also { instance = it }
            }
        }
    }

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val isShellActive = AtomicBoolean(false)

    var isEnabled: Boolean = false
    var isRootMode: Boolean = false
        private set

    init {
        detectAndInit()
    }

    fun detectAndInit() {
        executor.execute {
            // 1. Check if Root (su) is available
            val hasRoot = testCommand("su", "id\n")
            if (hasRoot) {
                isRootMode = true
                startPersistentProcess("su")
                Log.i(TAG, "Root shell (su) initialized for hardware input injection")
                return@execute
            }

            // 2. Check if standard shell (sh) has input execution permissions
            val hasSh = testCommand("sh", "input --help\n")
            if (hasSh) {
                isRootMode = false
                startPersistentProcess("sh")
                Log.i(TAG, "Standard shell (sh) initialized for hardware input injection")
            } else {
                Log.w(TAG, "Shell input execution not permitted without ADB or Root")
            }
        }
    }

    private fun testCommand(shellCmd: String, testInput: String): Boolean {
        return try {
            val p = ProcessBuilder(shellCmd).start()
            val out = BufferedWriter(OutputStreamWriter(p.outputStream))
            out.write(testInput)
            out.write("exit\n")
            out.flush()
            val code = p.waitFor()
            code == 0
        } catch (e: Exception) {
            false
        }
    }

    private fun startPersistentProcess(shellCmd: String) {
        try {
            close()
            val p = ProcessBuilder(shellCmd).redirectErrorStream(true).start()
            process = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream))
            isShellActive.set(true)
            isEnabled = true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start persistent shell process", e)
            isShellActive.set(false)
        }
    }

    fun sendKeyevent(androidKeyCode: Int) {
        if (!isShellActive.get()) return
        sendCommand("input keyevent $androidKeyCode\n")
    }

    fun sendTap(x: Float, y: Float) {
        if (!isShellActive.get()) return
        sendCommand("input tap ${x.toInt()} ${y.toInt()}\n")
    }

    fun sendSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 100L) {
        if (!isShellActive.get()) return
        sendCommand("input swipe ${startX.toInt()} ${startY.toInt()} ${endX.toInt()} ${endY.toInt()} $durationMs\n")
    }

    fun sendText(text: String) {
        if (!isShellActive.get() || text.isEmpty()) return
        // Escape special shell characters or split into words
        val sanitized = text.replace(" ", "%s").replace("\"", "\\\"").replace("'", "\\'")
        sendCommand("input text \"$sanitized\"\n")
    }

    private fun sendCommand(cmd: String) {
        executor.execute {
            try {
                writer?.let {
                    it.write(cmd)
                    it.flush()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write shell command: $cmd", e)
            }
        }
    }

    fun close() {
        try {
            writer?.write("exit\n")
            writer?.flush()
            writer?.close()
        } catch (ignored: Exception) {}
        writer = null
        try {
            process?.destroy()
        } catch (ignored: Exception) {}
        process = null
        isShellActive.set(false)
    }
}
