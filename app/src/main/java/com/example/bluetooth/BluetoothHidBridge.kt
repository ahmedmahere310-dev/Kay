package com.example.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.server.Modifiers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class PairedBtDevice(
    val name: String,
    val address: String
)

data class BluetoothBridgeState(
    val isSupported: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val hasPermissions: Boolean = false,
    val isEnabled: Boolean = false,
    val isProfileRegistered: Boolean = false,
    val isConnected: Boolean = false,
    val connectedDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val pairedDevices: List<PairedBtDevice> = emptyList(),
    val statusMessage: String = "Bluetooth HID Bridge idle"
)

/**
 * Turns an Android 9+ (API 28+) phone into a physical Bluetooth Combo Keyboard + Mouse + Media peripheral
 * using BluetoothHidDevice. Paired with a target tablet (e.g., Android 8 running Wins 10 Simulator),
 * the target tablet receives authentic OS-level cursor + hardware keyboard input over Bluetooth
 * without installing anything or needing Root/ADB on the target tablet.
 */
class BluetoothHidBridge private constructor(private val context: Context) {

    companion object {
        private const val TAG = "BluetoothHidBridge"
        private const val REPORT_ID_KEYBOARD = 1
        private const val REPORT_ID_MOUSE = 2
        private const val REPORT_ID_CONSUMER = 3

        @Volatile
        private var instance: BluetoothHidBridge? = null

        fun getInstance(context: Context): BluetoothHidBridge {
            return instance ?: synchronized(this) {
                instance ?: BluetoothHidBridge(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Composite USB HID Report Descriptor:
         * - Report ID 1: Standard 6-KRO Keyboard + Modifiers
         * - Report ID 2: 3-Button Relative Mouse + Vertical Wheel
         * - Report ID 3: Consumer Control (Volume Up/Down, Mute, Media, Home, Back)
         */
        val COMBO_HID_DESCRIPTOR: ByteArray = byteArrayOf(
            // --- REPORT ID 1: KEYBOARD ---
            0x05, 0x01,        // Usage Page (Generic Desktop)
            0x09, 0x06,        // Usage (Keyboard)
            0xA1.toByte(), 0x01, // Collection (Application)
            0x85.toByte(), 0x01, //   Report ID (1)
            // Modifier byte (8 bits)
            0x05, 0x07,        //   Usage Page (Keyboard/Keypad)
            0x19, 0xE0.toByte(), //   Usage Minimum (Left Control)
            0x29, 0xE7.toByte(), //   Usage Maximum (Right GUI)
            0x15, 0x00,        //   Logical Minimum (0)
            0x25, 0x01,        //   Logical Maximum (1)
            0x75, 0x01,        //   Report Size (1)
            0x95.toByte(), 0x08, //   Report Count (8)
            0x81.toByte(), 0x02, //   Input (Data, Variable, Absolute)
            // Reserved byte
            0x75, 0x08,        //   Report Size (8)
            0x95.toByte(), 0x01, //   Report Count (1)
            0x81.toByte(), 0x01, //   Input (Constant)
            // LED output report (5 LEDs + 3 padding bits)
            0x95.toByte(), 0x05, //   Report Count (5)
            0x75, 0x01,        //   Report Size (1)
            0x05, 0x08,        //   Usage Page (LEDs)
            0x19, 0x01,        //   Usage Minimum (Num Lock)
            0x29, 0x05,        //   Usage Maximum (Kana)
            0x91.toByte(), 0x02, //   Output (Data, Variable, Absolute)
            0x95.toByte(), 0x01, //   Report Count (1)
            0x75, 0x03,        //   Report Size (3)
            0x91.toByte(), 0x01, //   Output (Constant)
            // 6 Keycode slots (0x00..0x65)
            0x95.toByte(), 0x06, //   Report Count (6)
            0x75, 0x08,        //   Report Size (8)
            0x15, 0x00,        //   Logical Minimum (0)
            0x25, 0x65,        //   Logical Maximum (101)
            0x05, 0x07,        //   Usage Page (Keyboard/Keypad)
            0x19, 0x00,        //   Usage Minimum (0)
            0x29, 0x65,        //   Usage Maximum (101)
            0x81.toByte(), 0x00, //   Input (Data, Array, Absolute)
            0xC0.toByte(),     // End Collection

            // --- REPORT ID 2: MOUSE ---
            0x05, 0x01,        // Usage Page (Generic Desktop)
            0x09, 0x02,        // Usage (Mouse)
            0xA1.toByte(), 0x01, // Collection (Application)
            0x85.toByte(), 0x02, //   Report ID (2)
            0x09, 0x01,        //   Usage (Pointer)
            0xA1.toByte(), 0x00, //   Collection (Physical)
            // 3 Buttons (Left, Right, Middle)
            0x05, 0x09,        //     Usage Page (Button)
            0x19, 0x01,        //     Usage Minimum (Button 1)
            0x29, 0x03,        //     Usage Maximum (Button 3)
            0x15, 0x00,        //     Logical Minimum (0)
            0x25, 0x01,        //     Logical Maximum (1)
            0x95.toByte(), 0x03, //     Report Count (3)
            0x75, 0x01,        //     Report Size (1)
            0x81.toByte(), 0x02, //     Input (Data, Variable, Absolute)
            // 5 padding bits
            0x95.toByte(), 0x01, //     Report Count (1)
            0x75, 0x05,        //     Report Size (5)
            0x81.toByte(), 0x01, //     Input (Constant)
            // Relative X, Y (-127..127)
            0x05, 0x01,        //     Usage Page (Generic Desktop)
            0x09, 0x30,        //     Usage (X)
            0x09, 0x31,        //     Usage (Y)
            0x15, 0x81.toByte(), //     Logical Minimum (-127)
            0x25, 0x7F,        //     Logical Maximum (127)
            0x75, 0x08,        //     Report Size (8)
            0x95.toByte(), 0x02, //     Report Count (2)
            0x81.toByte(), 0x06, //     Input (Data, Variable, Relative)
            // Vertical Wheel (-127..127)
            0x09, 0x38,        //     Usage (Wheel)
            0x15, 0x81.toByte(), //     Logical Minimum (-127)
            0x25, 0x7F,        //     Logical Maximum (127)
            0x75, 0x08,        //     Report Size (8)
            0x95.toByte(), 0x01, //     Report Count (1)
            0x81.toByte(), 0x06, //     Input (Data, Variable, Relative)
            0xC0.toByte(),     //   End Collection (Physical)
            0xC0.toByte(),     // End Collection (Application)

            // --- REPORT ID 3: CONSUMER CONTROL (Volume / Media / Nav) ---
            0x05, 0x0C,        // Usage Page (Consumer Devices)
            0x09, 0x01,        // Usage (Consumer Control)
            0xA1.toByte(), 0x01, // Collection (Application)
            0x85.toByte(), 0x03, //   Report ID (3)
            0x15, 0x00,        //   Logical Minimum (0)
            0x25, 0x01,        //   Logical Maximum (1)
            0x75, 0x01,        //   Report Size (1)
            0x95.toByte(), 0x08, //   Report Count (8)
            0x09, 0xE9.toByte(), //   Bit 0: Volume Increment
            0x09, 0xEA.toByte(), //   Bit 1: Volume Decrement
            0x09, 0xE2.toByte(), //   Bit 2: Mute
            0x09, 0xCD.toByte(), //   Bit 3: Play/Pause
            0x09, 0xB5.toByte(), //   Bit 4: Next Track
            0x09, 0xB6.toByte(), //   Bit 5: Previous Track
            0x0A, 0x23, 0x02,  //   Bit 6: AC Home (0x0223)
            0x0A, 0x24, 0x02,  //   Bit 7: AC Back (0x0224)
            0x81.toByte(), 0x02, //   Input (Data, Variable, Absolute)
            0xC0.toByte()      // End Collection
        )
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val sendExecutor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(BluetoothBridgeState())
    val state: StateFlow<BluetoothBridgeState> = _state.asStateFlow()

    @Volatile
    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var connectedHost: BluetoothDevice? = null

    // Input state tracking
    private val stateLock = Any()
    private val activeHidKeys = LinkedHashSet<Byte>()
    private var heldModifiersMask: Int = 0
    private var heldMouseButtons: Int = 0
    private var remMouseX: Float = 0f
    private var remMouseY: Float = 0f

    val isConnectedToHost: Boolean
        get() = _state.value.isEnabled && _state.value.isConnected && connectedHost != null

    init {
        refreshStatus()
    }

    fun isSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && bluetoothAdapter != null
    }

    fun hasRequiredPermissions(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val connectOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
            val advertiseOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_ADVERTISE
            ) == PackageManager.PERMISSION_GRANTED
            return connectOk && advertiseOk
        }
        return true
    }

    fun refreshStatus() {
        val supported = isSupported()
        val btEnabled = try {
            bluetoothAdapter?.isEnabled == true
        } catch (_: Throwable) {
            false
        }
        val permsOk = hasRequiredPermissions()
        val bonded = if (supported && btEnabled && permsOk) fetchPairedDevices() else emptyList()

        _state.value = _state.value.copy(
            isSupported = supported,
            isBluetoothEnabled = btEnabled,
            hasPermissions = permsOk,
            pairedDevices = bonded
        )
    }

    @SuppressLint("MissingPermission")
    private fun fetchPairedDevices(): List<PairedBtDevice> {
        if (!hasRequiredPermissions()) return emptyList()
        return try {
            bluetoothAdapter?.bondedDevices?.map { dev ->
                PairedBtDevice(
                    name = dev.name ?: "Bluetooth Device",
                    address = dev.address
                )
            }?.sortedBy { it.name.lowercase() } ?: emptyList()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to query bonded devices: ${t.message}")
            emptyList()
        }
    }

    fun startBridge() {
        refreshStatus()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "Bluetooth HID Relay requires Android 9+ on the Relay Phone"
            )
            return
        }
        if (bluetoothAdapter == null) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "Bluetooth adapter unavailable on this device"
            )
            return
        }
        if (!hasRequiredPermissions()) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "Grant Nearby Devices permission to start Bluetooth Bridge"
            )
            return
        }
        if (!bluetoothAdapter.isEnabled) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "Turn on Bluetooth first"
            )
            return
        }
        if (_state.value.isEnabled && hidDevice != null && _state.value.isProfileRegistered) {
            return
        }

        _state.value = _state.value.copy(
            isEnabled = true,
            statusMessage = "Starting Bluetooth HID profile..."
        )
        startHidProfileP()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    private fun startHidProfileP() {
        try {
            val ok = bluetoothAdapter?.getProfileProxy(
                context,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                        if (profile == BluetoothProfile.HID_DEVICE && proxy is BluetoothHidDevice) {
                            hidDevice = proxy
                            registerHidAppP(proxy)
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        if (profile == BluetoothProfile.HID_DEVICE) {
                            hidDevice = null
                            connectedHost = null
                            _state.value = _state.value.copy(
                                isProfileRegistered = false,
                                isConnected = false,
                                connectedDeviceName = null,
                                connectedDeviceAddress = null,
                                statusMessage = "Bluetooth HID profile disconnected"
                            )
                        }
                    }
                },
                BluetoothProfile.HID_DEVICE
            ) ?: false

            if (!ok) {
                _state.value = _state.value.copy(
                    isEnabled = false,
                    statusMessage = "This device's Bluetooth stack does not expose HID_DEVICE"
                )
            }
        } catch (se: SecurityException) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "Missing Bluetooth permission: ${se.message}"
            )
        } catch (t: Throwable) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "Failed to initialize Bluetooth HID: ${t.message}"
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    private fun registerHidAppP(proxy: BluetoothHidDevice) {
        val sdpSettings = BluetoothHidDeviceAppSdpSettings(
            "TouchKey Wireless",
            "TouchKey Wireless Keyboard & Mouse Bridge",
            "TouchKey",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            COMBO_HID_DESCRIPTOR
        )

        val outQos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800, 9, 0, 11250, BluetoothHidDeviceAppQosSettings.MAX
        )

        val callback = object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                super.onAppStatusChanged(pluggedDevice, registered)
                Log.i(TAG, "HID app registered=$registered, plugged=${pluggedDevice?.address}")
                val bonded = fetchPairedDevices()
                if (registered) {
                    _state.value = _state.value.copy(
                        isProfileRegistered = true,
                        pairedDevices = bonded,
                        statusMessage = if (connectedHost != null) {
                            "Connected to ${_state.value.connectedDeviceName}"
                        } else {
                            "HID Ready — Pair or Connect to your Target Tablet"
                        }
                    )
                    if (pluggedDevice != null && connectedHost == null) {
                        try {
                            proxy.connect(pluggedDevice)
                        } catch (_: Throwable) {}
                    }
                } else {
                    _state.value = _state.value.copy(
                        isProfileRegistered = false,
                        isConnected = false,
                        connectedDeviceName = null,
                        connectedDeviceAddress = null,
                        statusMessage = "HID registration stopped"
                    )
                }
            }

            override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
                super.onConnectionStateChanged(device, state)
                val devName = try {
                    device?.name ?: device?.address ?: "Target Device"
                } catch (_: SecurityException) {
                    device?.address ?: "Target Device"
                }
                when (state) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        connectedHost = device
                        resetLocalInputState()
                        _state.value = _state.value.copy(
                            isConnected = true,
                            connectedDeviceName = devName,
                            connectedDeviceAddress = device?.address,
                            pairedDevices = fetchPairedDevices(),
                            statusMessage = "Connected to $devName — Relaying mouse & keyboard"
                        )
                    }
                    BluetoothProfile.STATE_CONNECTING -> {
                        _state.value = _state.value.copy(
                            statusMessage = "Connecting to $devName..."
                        )
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        if (connectedHost?.address == device?.address) {
                            connectedHost = null
                            resetLocalInputState()
                            _state.value = _state.value.copy(
                                isConnected = false,
                                connectedDeviceName = null,
                                connectedDeviceAddress = null,
                                statusMessage = if (_state.value.isEnabled) {
                                    "Disconnected from $devName — Ready to reconnect"
                                } else {
                                    "Bluetooth HID Bridge stopped"
                                }
                            )
                        }
                    }
                }
            }
        }

        try {
            val registered = proxy.registerApp(sdpSettings, null, outQos, sendExecutor, callback)
            if (!registered) {
                _state.value = _state.value.copy(
                    isEnabled = false,
                    statusMessage = "Device rejected Bluetooth HID registration"
                )
            }
        } catch (t: Throwable) {
            _state.value = _state.value.copy(
                isEnabled = false,
                statusMessage = "HID register error: ${t.message}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (!hasRequiredPermissions()) return
        val proxy = hidDevice
        if (proxy == null || !_state.value.isProfileRegistered) {
            startBridge()
            return
        }
        try {
            val device = bluetoothAdapter?.getRemoteDevice(address) ?: return
            _state.value = _state.value.copy(statusMessage = "Connecting to ${device.name ?: address}...")
            proxy.connect(device)
        } catch (t: Throwable) {
            _state.value = _state.value.copy(statusMessage = "Connect failed: ${t.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectDevice() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val proxy = hidDevice ?: return
        val host = connectedHost ?: return
        releaseAll()
        try {
            proxy.disconnect(host)
        } catch (_: Throwable) {}
    }

    @SuppressLint("MissingPermission")
    fun stopBridge() {
        releaseAll()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val host = connectedHost
                if (host != null) {
                    hidDevice?.disconnect(host)
                }
                hidDevice?.unregisterApp()
                hidDevice?.let { bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
            } catch (_: Throwable) {}
        }
        hidDevice = null
        connectedHost = null
        resetLocalInputState()
        _state.value = _state.value.copy(
            isEnabled = false,
            isProfileRegistered = false,
            isConnected = false,
            connectedDeviceName = null,
            connectedDeviceAddress = null,
            statusMessage = "Bluetooth HID Bridge stopped"
        )
    }

    private fun resetLocalInputState() {
        synchronized(stateLock) {
            activeHidKeys.clear()
            heldModifiersMask = 0
            heldMouseButtons = 0
            remMouseX = 0f
            remMouseY = 0f
        }
    }

    fun sendKeyDown(code: String, modifiers: Modifiers) {
        if (!isConnectedToHost) return
        synchronized(stateLock) {
            val modMask = HidKeycodeMapper.modifierMask(modifiers, code)
            heldModifiersMask = heldModifiersMask or modMask
            if (!HidKeycodeMapper.isModifierOnlyCode(code)) {
                val usage = HidKeycodeMapper.toHidUsage(code)
                if (usage != null && activeHidKeys.size < 6) {
                    activeHidKeys.add(usage)
                }
            }
            dispatchKeyboardReportLocked()
        }
    }

    fun sendKeyUp(code: String, modifiers: Modifiers) {
        if (!isConnectedToHost) return
        synchronized(stateLock) {
            val modMask = HidKeycodeMapper.modifierMask(modifiers, code)
            if (HidKeycodeMapper.isModifierOnlyCode(code)) {
                val single = HidKeycodeMapper.modifierMask(Modifiers(), code)
                heldModifiersMask = heldModifiersMask and single.inv()
            } else {
                heldModifiersMask = modMask
                val usage = HidKeycodeMapper.toHidUsage(code)
                if (usage != null) {
                    activeHidKeys.remove(usage)
                }
            }
            dispatchKeyboardReportLocked()
        }
    }

    fun sendAsciiText(text: String) {
        if (!isConnectedToHost || text.isEmpty()) return
        for (ch in text) {
            val pair = HidKeycodeMapper.asciiToHidKey(ch) ?: continue
            val mod = pair.first
            val usage = pair.second
            val downReport = byteArrayOf(mod, 0x00, usage, 0x00, 0x00, 0x00, 0x00, 0x00)
            val upReport = byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
            enqueueReport(REPORT_ID_KEYBOARD, downReport)
            enqueueReport(REPORT_ID_KEYBOARD, upReport)
        }
    }

    private fun dispatchKeyboardReportLocked() {
        val report = ByteArray(8)
        report[0] = (heldModifiersMask and 0xFF).toByte()
        report[1] = 0x00
        var idx = 2
        for (k in activeHidKeys) {
            if (idx >= 8) break
            report[idx++] = k
        }
        enqueueReport(REPORT_ID_KEYBOARD, report)
    }

    fun sendMouseMove(dx: Float, dy: Float) {
        if (!isConnectedToHost) return
        synchronized(stateLock) {
            remMouseX += dx
            remMouseY += dy
            var stepX = remMouseX.roundToInt()
            var stepY = remMouseY.roundToInt()
            remMouseX -= stepX
            remMouseY -= stepY

            while (stepX != 0 || stepY != 0) {
                val chunkX = stepX.coerceIn(-127, 127)
                val chunkY = stepY.coerceIn(-127, 127)
                stepX -= chunkX
                stepY -= chunkY

                val report = byteArrayOf(
                    (heldMouseButtons and 0x07).toByte(),
                    chunkX.toByte(),
                    chunkY.toByte(),
                    0x00
                )
                enqueueReport(REPORT_ID_MOUSE, report)
            }
        }
    }

    fun sendMouseClick(button: String, action: String) {
        if (!isConnectedToHost) return
        val mask = when (button) {
            "right" -> 0x02
            "middle" -> 0x04
            else -> 0x01
        }
        synchronized(stateLock) {
            when (action) {
                "down" -> {
                    heldMouseButtons = heldMouseButtons or mask
                    enqueueReport(
                        REPORT_ID_MOUSE,
                        byteArrayOf((heldMouseButtons and 0x07).toByte(), 0x00, 0x00, 0x00)
                    )
                }
                "up" -> {
                    heldMouseButtons = heldMouseButtons and mask.inv()
                    enqueueReport(
                        REPORT_ID_MOUSE,
                        byteArrayOf((heldMouseButtons and 0x07).toByte(), 0x00, 0x00, 0x00)
                    )
                }
                "click" -> {
                    val pressed = (heldMouseButtons or mask) and 0x07
                    val released = (heldMouseButtons and mask.inv()) and 0x07
                    heldMouseButtons = released
                    enqueueReport(REPORT_ID_MOUSE, byteArrayOf(pressed.toByte(), 0x00, 0x00, 0x00))
                    enqueueReport(REPORT_ID_MOUSE, byteArrayOf(released.toByte(), 0x00, 0x00, 0x00))
                }
                "double" -> {
                    val pressed = (heldMouseButtons or mask) and 0x07
                    val released = (heldMouseButtons and mask.inv()) and 0x07
                    heldMouseButtons = released
                    enqueueReport(REPORT_ID_MOUSE, byteArrayOf(pressed.toByte(), 0x00, 0x00, 0x00))
                    enqueueReport(REPORT_ID_MOUSE, byteArrayOf(released.toByte(), 0x00, 0x00, 0x00))
                    enqueueDelay(45L)
                    enqueueReport(REPORT_ID_MOUSE, byteArrayOf(pressed.toByte(), 0x00, 0x00, 0x00))
                    enqueueReport(REPORT_ID_MOUSE, byteArrayOf(released.toByte(), 0x00, 0x00, 0x00))
                }
            }
        }
    }

    fun sendMouseScroll(dy: Float) {
        if (!isConnectedToHost) return
        val wheelDelta = (-dy / 20f).roundToInt().coerceIn(-127, 127)
        if (wheelDelta == 0) return
        synchronized(stateLock) {
            val report = byteArrayOf(
                (heldMouseButtons and 0x07).toByte(),
                0x00,
                0x00,
                wheelDelta.toByte()
            )
            enqueueReport(REPORT_ID_MOUSE, report)
        }
    }

    fun sendTouchbarAction(action: String): Boolean {
        if (!isConnectedToHost) return false
        val consumerMask = when (action) {
            "volume_up" -> 0x01
            "volume_down" -> 0x02
            "mute" -> 0x04
            "media_play_pause" -> 0x08
            "media_next" -> 0x10
            "media_prev" -> 0x20
            "home" -> 0x40
            "back" -> 0x80
            else -> 0
        }
        if (consumerMask != 0) {
            enqueueReport(REPORT_ID_CONSUMER, byteArrayOf(consumerMask.toByte()))
            enqueueReport(REPORT_ID_CONSUMER, byteArrayOf(0x00))
            return true
        }
        return false
    }

    fun releaseAll() {
        synchronized(stateLock) {
            activeHidKeys.clear()
            heldModifiersMask = 0
            heldMouseButtons = 0
        }
        if (isConnectedToHost) {
            enqueueReport(REPORT_ID_KEYBOARD, ByteArray(8))
            enqueueReport(REPORT_ID_MOUSE, ByteArray(4))
            enqueueReport(REPORT_ID_CONSUMER, ByteArray(1))
        }
    }

    private fun enqueueDelay(ms: Long) {
        sendExecutor.execute {
            try {
                Thread.sleep(ms)
            } catch (_: InterruptedException) {}
        }
    }

    @SuppressLint("MissingPermission")
    private fun enqueueReport(reportId: Int, data: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val proxy = hidDevice ?: return
        val host = connectedHost ?: return
        sendExecutor.execute {
            try {
                proxy.sendReport(host, reportId, data)
            } catch (t: Throwable) {
                Log.w(TAG, "sendReport failed (id=$reportId): ${t.message}")
            }
        }
    }
}
