package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bluetooth.BluetoothBridgeState
import com.example.bluetooth.BluetoothHidBridge
import com.example.input.ActivityLogEntry
import com.example.input.CapabilitiesDetector
import com.example.input.HostCapabilities
import com.example.input.SystemDriverClient
import com.example.server.ConnectedClient
import com.example.server.NetworkUtils
import com.example.service.TouchKeyServerService
import com.example.update.AppUpdateManager
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TouchKeyUiState(
    val isServerRunning: Boolean = false,
    val serverIp: String = "127.0.0.1",
    val httpPort: Int = 8080,
    val wsPort: Int = 8081,
    val pairingPin: String = "----",
    val sessionToken: String = "",
    val serverUrl: String = "",
    val connectedClients: List<ConnectedClient> = emptyList(),
    val capabilities: HostCapabilities = HostCapabilities(
        accessibilityEnabled = false,
        imeEnabled = false,
        imeSelected = false,
        overlayPermission = false
    ),
    val eventLogs: List<ActivityLogEntry> = emptyList(),
    val showFloatingCursor: Boolean = true,
    val pointerSensitivity: Float = 1.0f,
    val isQrExpanded: Boolean = false,
    val isDriverDialogVisible: Boolean = false,
    val isBtBridgeDialogVisible: Boolean = false,
    val isUpdateDialogVisible: Boolean = false,
    val updateSourceInput: String = "",
    val isCheckingUpdate: Boolean = false,
    val updateResult: UpdateCheckResult? = null,
    val currentVersionLabel: String = "",
    val adbActivationCommand: String = "",
    val currentTab: Int = 0 // 0: Dashboard, 1: Live Logs, 2: System & Guide
)

class TouchKeyViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(TouchKeyUiState())
    val uiState: StateFlow<TouchKeyUiState> = _uiState.asStateFlow()

    private val btBridge = BluetoothHidBridge.getInstance(application)
    val btBridgeState: StateFlow<BluetoothBridgeState> = btBridge.state
    private val updateManager = AppUpdateManager(application)

    private var probeDriver: SystemDriverClient? = null

    init {
        val driver = SystemDriverClient(application)
        probeDriver = driver
        _uiState.value = _uiState.value.copy(
            adbActivationCommand = driver.getAdbActivationCommand(),
            updateSourceInput = updateManager.getSavedSource(),
            currentVersionLabel = updateManager.currentVersionLabel()
        )
        refreshCapabilities()
        startPeriodicSync()
    }

    private fun activeDriver(): SystemDriverClient {
        return TouchKeyServerService.instance?.inputDispatcher?.systemDriver ?: probeDriver!!
    }

    fun refreshCapabilities() {
        val srv = TouchKeyServerService.instance
        val driver = activeDriver()
        btBridge.refreshStatus()
        var caps = CapabilitiesDetector.check(getApplication())
        if (srv == null) {
            caps = caps.copy(
                shizukuInstalled = driver.isShizukuInstalled(),
                shizukuRunning = driver.isShizukuRunning(),
                shizukuPermissionGranted = driver.hasShizukuPermission(),
                systemDriverConnected = driver.isConnected,
                systemDriverMode = driver.driverMode,
                shellHardwareModeEnabled = caps.shellHardwareModeEnabled || driver.isConnected,
                isRootMode = caps.isRootMode || driver.driverMode == "ROOT" || driver.driverMode == "SHIZUKU_ROOT"
            )
        }
        val ip = NetworkUtils.getLocalIpAddress()
        _uiState.value = _uiState.value.copy(
            capabilities = caps,
            serverIp = if (!_uiState.value.isServerRunning) ip else _uiState.value.serverIp
        )
    }

    private fun startPeriodicSync() {
        viewModelScope.launch {
            while (true) {
                syncWithService()
                delay(1000)
            }
        }
    }

    private fun syncWithService() {
        val srv = TouchKeyServerService.instance
        if (srv != null && srv.isServerRunning.value) {
            val ip = srv.serverIp.value
            val port = srv.httpPort.value
            val token = srv.sessionToken.value
            val pin = srv.pairingPin.value
            val clients = srv.connectedClients.value
            val logs = srv.inputDispatcher.eventLogs.value
            val fullUrl = NetworkUtils.buildServerUrl(ip, port, token)
            val caps = CapabilitiesDetector.check(getApplication())

            _uiState.value = _uiState.value.copy(
                isServerRunning = true,
                serverIp = ip,
                httpPort = port,
                wsPort = srv.wsPort.value,
                pairingPin = pin,
                sessionToken = token,
                serverUrl = fullUrl,
                connectedClients = clients,
                capabilities = caps,
                eventLogs = logs
            )
        } else {
            val ip = NetworkUtils.getLocalIpAddress()
            val url = NetworkUtils.buildServerUrl(ip, _uiState.value.httpPort)
            _uiState.value = _uiState.value.copy(
                isServerRunning = false,
                serverIp = ip,
                serverUrl = url,
                connectedClients = emptyList()
            )
            refreshCapabilities()
        }
    }

    fun toggleServer() {
        val context = getApplication<Application>()
        if (_uiState.value.isServerRunning) {
            val intent = Intent(context, TouchKeyServerService::class.java).apply {
                action = TouchKeyServerService.ACTION_STOP
            }
            context.startService(intent)
            _uiState.value = _uiState.value.copy(isServerRunning = false)
        } else {
            val intent = Intent(context, TouchKeyServerService::class.java).apply {
                action = TouchKeyServerService.ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            _uiState.value = _uiState.value.copy(isServerRunning = true)
        }
        viewModelScope.launch {
            delay(500)
            syncWithService()
        }
    }

    fun regeneratePairing() {
        TouchKeyServerService.instance?.regeneratePairing()
        syncWithService()
    }

    fun disconnectClient(clientId: String) {
        TouchKeyServerService.instance?.disconnectClient(clientId)
    }

    fun clearLogs() {
        TouchKeyServerService.instance?.inputDispatcher?.clearLogs()
        _uiState.value = _uiState.value.copy(eventLogs = emptyList())
    }

    fun setTab(index: Int) {
        _uiState.value = _uiState.value.copy(currentTab = index)
    }

    fun setQrExpanded(expanded: Boolean) {
        _uiState.value = _uiState.value.copy(isQrExpanded = expanded)
    }

    fun setDriverDialogVisible(visible: Boolean) {
        refreshCapabilities()
        _uiState.value = _uiState.value.copy(isDriverDialogVisible = visible)
    }

    fun setBtBridgeDialogVisible(visible: Boolean) {
        btBridge.refreshStatus()
        _uiState.value = _uiState.value.copy(isBtBridgeDialogVisible = visible)
    }

    fun setUpdateDialogVisible(visible: Boolean) {
        _uiState.value = _uiState.value.copy(isUpdateDialogVisible = visible)
    }

    fun setUpdateSourceInput(value: String) {
        _uiState.value = _uiState.value.copy(updateSourceInput = value)
    }

    fun checkForAppUpdate(sourceOverride: String? = null) {
        val source = sourceOverride ?: _uiState.value.updateSourceInput
        if (sourceOverride != null) {
            _uiState.value = _uiState.value.copy(updateSourceInput = sourceOverride)
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCheckingUpdate = true, updateResult = null)
            val result = updateManager.checkForUpdate(source)
            _uiState.value = _uiState.value.copy(isCheckingUpdate = false, updateResult = result)
        }
    }

    fun downloadAppUpdate(url: String): Boolean {
        return updateManager.openUpdateInBrowser(url)
    }

    fun startBluetoothBridge() {
        btBridge.startBridge()
        refreshCapabilities()
    }

    fun stopBluetoothBridge() {
        btBridge.stopBridge()
        refreshCapabilities()
    }

    fun refreshBluetoothStatus() {
        btBridge.refreshStatus()
    }

    fun connectBluetoothTarget(address: String) {
        btBridge.connectToDevice(address)
    }

    fun disconnectBluetoothTarget() {
        btBridge.disconnectDevice()
    }

    fun connectViaShizuku(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        val driver = activeDriver()
        driver.connectViaShizuku { success, status ->
            if (success) {
                TouchKeyServerService.instance?.inputDispatcher?.systemDriver?.let { srvDriver ->
                    if (srvDriver !== driver) {
                        srvDriver.connectAsync { _, _ -> }
                    }
                }
            }
            viewModelScope.launch {
                refreshCapabilities()
                onComplete(success, status)
            }
        }
    }

    fun openShizukuApp(): Boolean {
        return activeDriver().openShizukuApp()
    }

    fun tryRootSystemDriver(onComplete: (Boolean) -> Unit = {}) {
        val driver = activeDriver()
        driver.tryRootAutoStart { success, _ ->
            if (success) {
                TouchKeyServerService.instance?.inputDispatcher?.systemDriver?.let { srvDriver ->
                    if (srvDriver !== driver) {
                        srvDriver.connectAsync { _, _ -> }
                    }
                }
            }
            viewModelScope.launch {
                refreshCapabilities()
                onComplete(success)
            }
        }
    }

    fun reconnectSystemDriver(onComplete: (Boolean) -> Unit = {}) {
        val driver = activeDriver()
        driver.connectAsync { success, _ ->
            if (success) {
                TouchKeyServerService.instance?.inputDispatcher?.systemDriver?.let { srvDriver ->
                    if (srvDriver !== driver) {
                        srvDriver.connectAsync { _, _ -> }
                    }
                }
            }
            viewModelScope.launch {
                refreshCapabilities()
                onComplete(success)
            }
        }
    }

    fun setFloatingCursor(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(showFloatingCursor = enabled)
        TouchKeyServerService.instance?.inputDispatcher?.showPointerOverlay = enabled
    }

    fun setSensitivity(value: Float) {
        _uiState.value = _uiState.value.copy(pointerSensitivity = value)
        TouchKeyServerService.instance?.inputDispatcher?.pointerSensitivity = value
    }

    fun openAccessibilitySettings(context: Context) {
        CapabilitiesDetector.openAccessibilitySettings(context)
    }

    fun openImeSettings(context: Context) {
        CapabilitiesDetector.openImeSettings(context)
    }

    fun showImePicker(context: Context) {
        CapabilitiesDetector.showImePicker(context)
    }

    fun openOverlaySettings(context: Context) {
        CapabilitiesDetector.openOverlaySettings(context)
    }

    override fun onCleared() {
        probeDriver?.close()
        super.onCleared()
    }
}
