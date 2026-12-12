package com.example.input

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import com.example.bluetooth.BluetoothHidBridge
import com.example.service.TouchKeyAccessibilityService
import com.example.service.TouchKeyInputMethodService
import com.example.service.TouchKeyServerService
import rikka.shizuku.Shizuku

data class HostCapabilities(
    val accessibilityEnabled: Boolean,
    val imeEnabled: Boolean,
    val imeSelected: Boolean,
    val overlayPermission: Boolean,
    val btBridgeSupported: Boolean = false,
    val btBridgeActive: Boolean = false,
    val btConnectedDeviceName: String? = null,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuPermissionGranted: Boolean = false,
    val systemDriverConnected: Boolean = false,
    val systemDriverMode: String = "NONE",
    val shellHardwareModeEnabled: Boolean = false,
    val isRootMode: Boolean = false,
    val audioControlSupported: Boolean = true,
    val gestureInjectionSupported: Boolean = true,
    val androidVersion: String = Build.VERSION.RELEASE,
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}"
) {
    fun toMap(): Map<String, Boolean> {
        return mapOf(
            "accessibility" to accessibilityEnabled,
            "ime" to imeEnabled,
            "imeSelected" to imeSelected,
            "overlay" to overlayPermission,
            "btBridgeActive" to btBridgeActive,
            "shizukuRunning" to shizukuRunning,
            "systemDriver" to systemDriverConnected,
            "hardwareMode" to shellHardwareModeEnabled,
            "root" to isRootMode,
            "audio" to audioControlSupported,
            "gestures" to gestureInjectionSupported
        )
    }
}

object CapabilitiesDetector {

    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    fun check(context: Context): HostCapabilities {
        val accessibilityEnabled = isAccessibilityServiceEnabled(context) || TouchKeyAccessibilityService.instance != null
        val (imeEnabled, imeSelected) = checkImeStatus(context)
        val overlayPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
        val shell = ShellInputEngine.getOrCreate()
        val sysDriver = TouchKeyServerService.instance?.inputDispatcher?.systemDriver
        val btBridge = BluetoothHidBridge.getInstance(context)
        val btState = btBridge.state.value

        val shizukuInstalled = sysDriver?.isShizukuInstalled() ?: isPackageInstalled(context, SHIZUKU_PACKAGE)
        val shizukuRunning = sysDriver?.isShizukuRunning() ?: safePingShizuku()
        val shizukuPermission = sysDriver?.hasShizukuPermission() ?: safeCheckShizukuPermission(shizukuRunning)

        return HostCapabilities(
            accessibilityEnabled = accessibilityEnabled,
            imeEnabled = imeEnabled || TouchKeyInputMethodService.instance != null,
            imeSelected = imeSelected,
            overlayPermission = overlayPerm,
            btBridgeSupported = btBridge.isSupported(),
            btBridgeActive = btBridge.isConnectedToHost,
            btConnectedDeviceName = btState.connectedDeviceName,
            shizukuInstalled = shizukuInstalled,
            shizukuRunning = shizukuRunning,
            shizukuPermissionGranted = shizukuPermission,
            systemDriverConnected = sysDriver?.isConnected ?: false,
            systemDriverMode = sysDriver?.driverMode ?: "NONE",
            shellHardwareModeEnabled = shell.isEnabled || (sysDriver?.isConnected == true),
            isRootMode = shell.isRootMode || (sysDriver?.driverMode == "ROOT") || (sysDriver?.driverMode == "SHIZUKU_ROOT"),
            audioControlSupported = true,
            gestureInjectionSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
        )
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun safePingShizuku(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    private fun safeCheckShizukuPermission(shizukuRunning: Boolean): Boolean {
        return try {
            if (!shizukuRunning || Shizuku.isPreV11()) false
            else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (TouchKeyAccessibilityService.instance != null) return true
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        val pkg = context.packageName
        return enabledServices.any {
            it.resolveInfo.serviceInfo.packageName == pkg &&
                it.resolveInfo.serviceInfo.name.contains("TouchKeyAccessibilityService")
        }
    }

    private fun checkImeStatus(context: Context): Pair<Boolean, Boolean> {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return Pair(false, false)
        val enabledImes = imm.enabledInputMethodList
        val pkg = context.packageName
        val isEnabled = enabledImes.any { it.packageName == pkg }

        val defaultIme = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val isSelected = defaultIme.contains(pkg)

        return Pair(isEnabled, isSelected)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun openImeSettings(context: Context) {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun openOverlaySettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        }
    }

    fun showImePicker(context: Context) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }
}
