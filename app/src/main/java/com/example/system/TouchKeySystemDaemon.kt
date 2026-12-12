package com.example.system

import android.os.Looper
import android.view.KeyEvent
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Standalone privileged daemon launched via `app_process` under UID 0 (Root) or UID 2000 (PC ADB Shell).
 * Delegates all MotionEvent (SOURCE_MOUSE) and KeyEvent (SOURCE_KEYBOARD) synthesis to InputInjectorCore.
 *
 * Strictly binds to 127.0.0.1 (loopback only) and accepts only structured input commands.
 */
object TouchKeySystemDaemon {

    const val PORT = 28989

    private val core = InputInjectorCore()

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

        if (!core.init()) {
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
                core.releaseAll()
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
                    core.setScreenSize(w, h)
                }
            }
            "MOVE" -> {
                if (parts.size >= 3) {
                    val dx = parts[1].toFloatOrNull() ?: return
                    val dy = parts[2].toFloatOrNull() ?: return
                    core.moveBy(dx, dy)
                }
            }
            "MOVETO" -> {
                if (parts.size >= 3) {
                    val x = parts[1].toFloatOrNull() ?: return
                    val y = parts[2].toFloatOrNull() ?: return
                    core.moveTo(x, y)
                }
            }
            "MBTN" -> {
                // MBTN <left|right|middle> <down|up|click|double> [x y]
                if (parts.size >= 3) {
                    val x = if (parts.size >= 5) parts[3].toFloatOrNull() ?: Float.NaN else Float.NaN
                    val y = if (parts.size >= 5) parts[4].toFloatOrNull() ?: Float.NaN else Float.NaN
                    core.mouseButton(parts[1], parts[2], x, y)
                }
            }
            "SCROLL" -> {
                // SCROLL <dx> <dy> [x y]
                if (parts.size >= 3) {
                    val dx = parts[1].toFloatOrNull() ?: 0f
                    val dy = parts[2].toFloatOrNull() ?: 0f
                    val x = if (parts.size >= 5) parts[3].toFloatOrNull() ?: Float.NaN else Float.NaN
                    val y = if (parts.size >= 5) parts[4].toFloatOrNull() ?: Float.NaN else Float.NaN
                    core.mouseScroll(dx, dy, x, y)
                }
            }
            "KEY" -> {
                // KEY <down|up> <keyCode> <metaState>
                if (parts.size >= 4) {
                    val action = if (parts[1] == "down") KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                    val keyCode = parts[2].toIntOrNull() ?: return
                    val metaState = parts[3].toIntOrNull() ?: 0
                    core.sendKey(action, keyCode, metaState)
                }
            }
            "KEYTAP" -> {
                if (parts.size >= 3) {
                    val keyCode = parts[1].toIntOrNull() ?: return
                    val metaState = parts[2].toIntOrNull() ?: 0
                    core.sendKey(KeyEvent.ACTION_DOWN, keyCode, metaState)
                    core.sendKey(KeyEvent.ACTION_UP, keyCode, metaState)
                }
            }
            "TEXT" -> {
                val text = cmd.removePrefix("TEXT ")
                core.sendAsciiText(text)
            }
            "RELEASE_ALL" -> core.releaseAll()
        }
    }
}
