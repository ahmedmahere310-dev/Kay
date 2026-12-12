package com.example.input

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import com.example.server.Modifiers
import com.example.system.ISystemInputService
import com.example.system.ShizukuInputUserService
import com.example.system.TouchKeySystemDaemon
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privileged System Input Driver client supporting two transports:
 * 1) Shizuku UserService (UID 2000 ADB Shell or UID 0 Root) — one-tap activation on Android 8+ without Termux.
 * 2) Loopback TouchKeySystemDaemon on 127.0.0.1:28989 (via Root `su` or PC `adb shell`).
 */
class SystemDriverClient(private val context: Context) {

    companion object {
        private const val TAG = "SystemDriverClient"
        private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val SHIZUKU_PERMISSION_CODE = 2899
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val connecting = AtomicBoolean(false)

    // Transport 1: Shizuku UserService Binder
    @Volatile
    private var shizukuService: ISystemInputService? = null
    private var shizukuBound = false
    private var pendingShizukuCallback: ((Boolean, String) -> Unit)? = null

    // Transport 2: Loopback TCP Socket (Root / PC ADB)
    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var writer: PrintWriter? = null

    @Volatile
    private var socketConnected: Boolean = false

    @Volatile
    private var socketMode: String = "NONE"

    @Volatile
    private var shizukuMode: String = "NONE"

    val isConnected: Boolean
        get() = isShizukuConnected() || socketConnected

    val driverMode: String
        get() = when {
            isShizukuConnected() -> shizukuMode
            socketConnected -> socketMode
            else -> "NONE"
        }

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuInputUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("input_driver")
            .version(1)
    }

    private val shizukuServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null || !service.pingBinder()) {
                shizukuService = null
                shizukuBound = false
                shizukuMode = "NONE"
                pendingShizukuCallback?.invoke(false, "NONE")
                pendingShizukuCallback = null
                return
            }

            try {
                val aidl = ISystemInputService.Stub.asInterface(service)
                val uid = try { aidl.uid } catch (_: Throwable) { -1 }
                shizukuService = aidl
                shizukuBound = true
                shizukuMode = if (uid == 0) "SHIZUKU_ROOT" else "SHIZUKU"
                sendScreenDimensionsToShizuku(aidl)
                Log.i(TAG, "Connected to ShizukuInputUserService (uid=$uid, mode=$shizukuMode)")
                pendingShizukuCallback?.invoke(true, shizukuMode)
                pendingShizukuCallback = null
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to bind Shizuku AIDL interface", t)
                shizukuService = null
                shizukuBound = false
                shizukuMode = "NONE"
                pendingShizukuCallback?.invoke(false, "NONE")
                pendingShizukuCallback = null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shizukuService = null
            shizukuBound = false
            shizukuMode = "NONE"
            Log.w(TAG, "ShizukuInputUserService disconnected")
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Log.i(TAG, "Shizuku binder received")
        if (hasShizukuPermission() && !isShizukuConnected()) {
            bindShizukuServiceInternal()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Log.w(TAG, "Shizuku binder died")
        shizukuService = null
        shizukuBound = false
        shizukuMode = "NONE"
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                Log.i(TAG, "Shizuku permission granted")
                bindShizukuServiceInternal()
            } else {
                Log.w(TAG, "Shizuku permission denied")
                pendingShizukuCallback?.invoke(false, "PERMISSION_DENIED")
                pendingShizukuCallback = null
            }
        }
    }

    init {
        registerShizukuListeners()
        connectAsync()
    }

    private fun registerShizukuListeners() {
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (t: Throwable) {
            Log.w(TAG, "Shizuku listener init skipped: ${t.message}")
        }
    }

    fun isShizukuInstalled(): Boolean {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun isShizukuRunning(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun hasShizukuPermission(): Boolean {
        return try {
            if (!isShizukuRunning() || Shizuku.isPreV11()) return false
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun isShizukuConnected(): Boolean {
        val srv = shizukuService ?: return false
        return try {
            srv.asBinder().isBinderAlive
        } catch (_: Throwable) {
            false
        }
    }

    fun openShizukuApp(): Boolean {
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun connectViaShizuku(onResult: (Boolean, String) -> Unit) {
        if (isShizukuConnected()) {
            onResult(true, shizukuMode)
            return
        }
        if (!isShizukuInstalled()) {
            onResult(false, "NOT_INSTALLED")
            return
        }
        if (!isShizukuRunning()) {
            onResult(false, "SHIZUKU_NOT_RUNNING")
            return
        }

        pendingShizukuCallback = onResult
        if (hasShizukuPermission()) {
            bindShizukuServiceInternal()
        } else {
            try {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_CODE)
            } catch (t: Throwable) {
                pendingShizukuCallback = null
                onResult(false, "ERROR")
            }
        }
    }

    private fun bindShizukuServiceInternal() {
        try {
            Shizuku.bindUserService(userServiceArgs, shizukuServiceConnection)
        } catch (t: Throwable) {
            Log.e(TAG, "bindUserService failed: ${t.message}")
            pendingShizukuCallback?.invoke(false, "BIND_FAILED")
            pendingShizukuCallback = null
        }
    }

    fun getAdbActivationCommand(): String {
        val apkPath = try {
            context.packageCodePath
        } catch (_: Exception) {
            "$(pm path ${context.packageName} | cut -d: -f2)"
        }
        return "adb shell \"CLASSPATH=$apkPath nohup /system/bin/app_process / com.example.system.TouchKeySystemDaemon >/dev/null 2>&1 &\""
    }

    fun connectAsync(onResult: ((Boolean, String) -> Unit)? = null) {
        if (isShizukuConnected()) {
            onResult?.invoke(true, shizukuMode)
            return
        }
        if (isShizukuRunning() && hasShizukuPermission()) {
            if (onResult != null) pendingShizukuCallback = onResult
            bindShizukuServiceInternal()
            return
        }

        if (connecting.getAndSet(true)) return
        executor.execute {
            try {
                if (tryConnectSocket()) {
                    onResult?.invoke(true, socketMode)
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
                onResult?.invoke(true, socketMode)
                return@execute
            }

            try {
                val apkPath = context.packageCodePath
                val launchCmd = "CLASSPATH=$apkPath nohup /system/bin/app_process / com.example.system.TouchKeySystemDaemon >/dev/null 2>&1 &\n"
                val proc = ProcessBuilder("su").start()
                proc.outputStream.write(launchCmd.toByteArray())
                proc.outputStream.write("exit\n".toByteArray())
                proc.outputStream.flush()
                proc.waitFor()
                Thread.sleep(350)

                val ok = tryConnectSocket()
                onResult?.invoke(ok, socketMode)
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
            s.connect(InetSocketAddress("127.0.0.1", TouchKeySystemDaemon.PORT), 400)
            s.tcpNoDelay = true
            s.soTimeout = 1000

            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val w = PrintWriter(s.getOutputStream(), true)

            val greeting = reader.readLine() ?: ""
            if (greeting.startsWith("READY")) {
                s.soTimeout = 0
                socket = s
                writer = w
                socketConnected = true
                socketMode = greeting.removePrefix("READY").trim().ifBlank { "SYSTEM" }
                sendScreenDimensionsToSocket()
                Log.i(TAG, "Connected to TouchKeySystemDaemon in mode: $socketMode")
                true
            } else {
                s.close()
                false
            }
        } catch (_: Exception) {
            socketConnected = false
            socketMode = "NONE"
            false
        }
    }

    private fun getScreenDimensions(): Pair<Int, Int>? {
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                Pair(metrics.widthPixels, metrics.heightPixels)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun sendScreenDimensionsToSocket() {
        val dims = getScreenDimensions() ?: return
        writer?.println("SCREEN ${dims.first} ${dims.second}")
    }

    private fun sendScreenDimensionsToShizuku(aidl: ISystemInputService) {
        val dims = getScreenDimensions() ?: return
        try {
            aidl.setScreenSize(dims.first.toFloat(), dims.second.toFloat())
        } catch (_: Throwable) {}
    }

    fun sendMouseMoveTo(x: Float, y: Float) {
        val aidl = shizukuService
        if (aidl != null) {
            executor.execute {
                try {
                    aidl.injectMouseMoveTo(x, y)
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        enqueueSocket("MOVETO $x $y")
    }

    fun sendMouseMove(dx: Float, dy: Float) {
        val aidl = shizukuService
        if (aidl != null) {
            executor.execute {
                try {
                    aidl.injectMouseMoveBy(dx, dy)
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        enqueueSocket("MOVE $dx $dy")
    }

    fun sendMouseClick(button: String, action: String, x: Float = Float.NaN, y: Float = Float.NaN) {
        val aidl = shizukuService
        if (aidl != null) {
            executor.execute {
                try {
                    aidl.injectMouseButton(button, action, x, y)
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        if (!x.isNaN() && !y.isNaN()) {
            enqueueSocket("MBTN $button $action $x $y")
        } else {
            enqueueSocket("MBTN $button $action")
        }
    }

    fun sendMouseScroll(dx: Float, dy: Float, x: Float = Float.NaN, y: Float = Float.NaN) {
        val aidl = shizukuService
        if (aidl != null) {
            executor.execute {
                try {
                    aidl.injectMouseScroll(dx, dy, x, y)
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        if (!x.isNaN() && !y.isNaN()) {
            enqueueSocket("SCROLL $dx $dy $x $y")
        } else {
            enqueueSocket("SCROLL $dx $dy")
        }
    }

    fun sendKey(isDown: Boolean, keyCode: Int, modifiers: Modifiers) {
        val meta = buildMetaState(modifiers)
        val aidl = shizukuService
        if (aidl != null) {
            val action = if (isDown) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
            executor.execute {
                try {
                    aidl.injectKey(action, keyCode, meta)
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        val dir = if (isDown) "down" else "up"
        enqueueSocket("KEY $dir $keyCode $meta")
    }

    fun sendAsciiText(text: String) {
        val aidl = shizukuService
        if (aidl != null) {
            executor.execute {
                try {
                    aidl.injectAsciiText(text)
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        enqueueSocket("TEXT $text")
    }

    fun releaseAll() {
        val aidl = shizukuService
        if (aidl != null) {
            executor.execute {
                try {
                    aidl.releaseAll()
                } catch (t: Throwable) {
                    handleShizukuError(t)
                }
            }
            return
        }
        enqueueSocket("RELEASE_ALL")
    }

    private fun handleShizukuError(t: Throwable) {
        Log.w(TAG, "Shizuku IPC error: ${t.message}")
        if (!isShizukuConnected()) {
            shizukuService = null
            shizukuBound = false
            shizukuMode = "NONE"
        }
    }

    private fun enqueueSocket(line: String) {
        if (!socketConnected) return
        executor.execute {
            try {
                val w = writer
                if (w == null || w.checkError()) {
                    handleBrokenPipe()
                } else {
                    w.println(line)
                }
            } catch (_: Exception) {
                handleBrokenPipe()
            }
        }
    }

    private fun handleBrokenPipe() {
        closeSocketOnly()
        socketConnected = false
        socketMode = "NONE"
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
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {}

        if (shizukuBound) {
            try {
                Shizuku.unbindUserService(userServiceArgs, shizukuServiceConnection, true)
            } catch (_: Throwable) {}
            shizukuBound = false
            shizukuService = null
            shizukuMode = "NONE"
        }
        handleBrokenPipe()
    }
}
