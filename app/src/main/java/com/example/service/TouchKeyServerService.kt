package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.input.CapabilitiesDetector
import com.example.input.InputDispatcher
import com.example.server.ConnectedClient
import com.example.server.HttpStaticServer
import com.example.server.NetworkUtils
import com.example.server.TouchKeyWebSocketServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class TouchKeyServerService : Service() {

    companion object {
        private const val TAG = "TouchKeyServerService"
        const val ACTION_START = "com.example.touchkey.START_SERVER"
        const val ACTION_STOP = "com.example.touchkey.STOP_SERVER"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "touchkey_service_channel"

        @Volatile
        var instance: TouchKeyServerService? = null
            private set
    }

    inner class LocalBinder : Binder() {
        fun getService(): TouchKeyServerService = this@TouchKeyServerService
    }

    private val binder = LocalBinder()

    lateinit var inputDispatcher: InputDispatcher
        private set

    private var httpServer: HttpStaticServer? = null
    private var wsServer: TouchKeyWebSocketServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    // Server State
    private val _isServerRunning = MutableStateFlow(false)
    val isServerRunning = _isServerRunning.asStateFlow()

    private val _serverIp = MutableStateFlow("127.0.0.1")
    val serverIp = _serverIp.asStateFlow()

    private val _httpPort = MutableStateFlow(8080)
    val httpPort = _httpPort.asStateFlow()

    private val _wsPort = MutableStateFlow(8081)
    val wsPort = _wsPort.asStateFlow()

    private val _pairingPin = MutableStateFlow(generatePin())
    val pairingPin = _pairingPin.asStateFlow()

    private val _sessionToken = MutableStateFlow(generateToken())
    val sessionToken = _sessionToken.asStateFlow()

    private val _connectedClients = MutableStateFlow<List<ConnectedClient>>(emptyList())
    val connectedClients = _connectedClients.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        instance = this
        inputDispatcher = InputDispatcher(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopServer()
            ACTION_START -> startServer()
        }
        return START_NOT_STICKY
    }

    fun startServer(customHttpPort: Int = 8080, customWsPort: Int = 8081) {
        if (_isServerRunning.value) return

        _httpPort.value = customHttpPort
        _wsPort.value = customWsPort
        _serverIp.value = NetworkUtils.getLocalIpAddress()

        // Acquire WakeLock & WifiLock to keep connection alive
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TouchKey:ServerWakeLock").apply {
                acquire(12 * 60 * 60 * 1000L) // 12 hours timeout
            }
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "TouchKey:WifiLock").apply {
                acquire()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire wake/wifi locks", e)
        }

        // Start HTTP Server
        httpServer = HttpStaticServer(
            context = this,
            port = _httpPort.value,
            wsPort = _wsPort.value
        ).apply {
            start()
        }

        // Start WebSocket Server
        wsServer = TouchKeyWebSocketServer(
            wsPort = _wsPort.value,
            inputDispatcher = inputDispatcher,
            getExpectedPin = { _pairingPin.value },
            getExpectedToken = { _sessionToken.value },
            getCapabilities = { CapabilitiesDetector.check(this) },
            onClientsChanged = { clients ->
                _connectedClients.value = clients
                updateNotification()
            }
        ).apply {
            start()
        }

        _isServerRunning.value = true
        if (inputDispatcher.showPointerOverlay && !inputDispatcher.bluetoothHidBridge.isConnectedToHost) {
            inputDispatcher.pointerManager.showOverlay()
        }
        inputDispatcher.systemDriver.connectAsync()
        inputDispatcher.log("SYSTEM", "Server started", "http://${_serverIp.value}:${_httpPort.value}")

        // Start Foreground Notification
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    fun stopServer() {
        if (!_isServerRunning.value) return

        try {
            httpServer?.stop()
            httpServer = null

            wsServer?.stop()
            wsServer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping servers", e)
        }

        try {
            wakeLock?.release()
            wakeLock = null
            wifiLock?.release()
            wifiLock = null
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing locks", e)
        }

        _isServerRunning.value = false
        _connectedClients.value = emptyList()
        inputDispatcher.pointerManager.hideOverlay()
        inputDispatcher.log("SYSTEM", "Server stopped")

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun regeneratePairing() {
        _pairingPin.value = generatePin()
        _sessionToken.value = generateToken()
        inputDispatcher.log("SECURITY", "Generated new pairing PIN: ${_pairingPin.value}")
    }

    fun disconnectClient(clientId: String) {
        wsServer?.disconnectClient(clientId)
    }

    private fun generatePin(): String {
        return (1000..9999).random().toString()
    }

    private fun generateToken(): String {
        return UUID.randomUUID().toString().substring(0, 8)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TouchKey Server",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows active TouchKey wireless server status"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingLaunch = PendingIntent.getActivity(
            this, 0, launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, TouchKeyServerService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        val clientCount = _connectedClients.value.size
        val url = "http://${_serverIp.value}:${_httpPort.value}"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("TouchKey Server Active")
            .setContentText("$url • $clientCount client(s) connected")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(pendingLaunch)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Server", pendingStop)
            .build()
    }

    private fun updateNotification() {
        if (!_isServerRunning.value) return
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        stopServer()
        try {
            inputDispatcher.pointerManager.destroy()
        } catch (_: Throwable) {}
        try {
            inputDispatcher.systemDriver.close()
        } catch (_: Throwable) {}
        if (instance == this) {
            instance = null
        }
        super.onDestroy()
    }
}
