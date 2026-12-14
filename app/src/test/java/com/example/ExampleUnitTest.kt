package com.example

import android.view.KeyEvent
import com.example.input.KeycodeMapper
import com.example.server.InboundEvent
import com.example.server.NetworkUtils
import com.example.server.ProtocolParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun testKeycodeMapper() {
        assertEquals(KeyEvent.KEYCODE_A, KeycodeMapper.toAndroidKeyCode("KeyA"))
        assertEquals(KeyEvent.KEYCODE_ENTER, KeycodeMapper.toAndroidKeyCode("Enter"))
        assertEquals(KeyEvent.KEYCODE_DEL, KeycodeMapper.toAndroidKeyCode("Backspace"))
        assertEquals(KeyEvent.KEYCODE_ESCAPE, KeycodeMapper.toAndroidKeyCode("Escape"))
        assertEquals(KeyEvent.KEYCODE_SPACE, KeycodeMapper.toAndroidKeyCode("Space"))
        assertEquals(KeyEvent.KEYCODE_F1, KeycodeMapper.toAndroidKeyCode("F1"))
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, KeycodeMapper.toAndroidKeyCode("ArrowUp"))
    }

    @Test
    fun testProtocolParsing() {
        val jsonKey = "{\"type\":\"key_down\",\"code\":\"KeyA\",\"key\":\"a\",\"modifiers\":{\"ctrl\":true,\"shift\":false}}"
        val event = ProtocolParser.parse(jsonKey)
        assertTrue(event is InboundEvent.KeyDown)
        val kd = event as InboundEvent.KeyDown
        assertEquals("KeyA", kd.code)
        assertEquals("a", kd.key)
        assertTrue(kd.modifiers.ctrl)

        val jsonMouse = "{\"type\":\"mouse_move\",\"dx\":15.5,\"dy\":-8.2}"
        val mouseEvent = ProtocolParser.parse(jsonMouse)
        assertTrue(mouseEvent is InboundEvent.MouseMove)
        val mm = mouseEvent as InboundEvent.MouseMove
        assertEquals(15.5f, mm.dx, 0.01f)
        assertEquals(-8.2f, mm.dy, 0.01f)

        val jsonTouchbar = "{\"type\":\"touchbar\",\"action\":\"volume_up\"}"
        val tbEvent = ProtocolParser.parse(jsonTouchbar)
        assertTrue(tbEvent is InboundEvent.TouchbarAction)
        assertEquals("volume_up", (tbEvent as InboundEvent.TouchbarAction).action)

        val jsonOpenUrl = "{\"type\":\"open_url\",\"url\":\"https://example.com\"}"
        val openUrlEvent = ProtocolParser.parse(jsonOpenUrl)
        assertTrue(openUrlEvent is InboundEvent.OpenUrl)
        assertEquals("https://example.com", (openUrlEvent as InboundEvent.OpenUrl).url)
    }

    @Test
    fun testNetworkUtilsBuildUrl() {
        val url = NetworkUtils.buildServerUrl("192.168.1.10", 8080, "abc123")
        assertEquals("http://192.168.1.10:8080/?token=abc123", url)

        val plainUrl = NetworkUtils.buildServerUrl("192.168.1.10", 8080, null)
        assertEquals("http://192.168.1.10:8080", plainUrl)
    }

    @Test
    fun testHidKeycodeMapper() {
        assertEquals(0x04.toByte(), com.example.bluetooth.HidKeycodeMapper.toHidUsage("KeyA"))
        assertEquals(0x28.toByte(), com.example.bluetooth.HidKeycodeMapper.toHidUsage("Enter"))
        assertEquals(0x2A.toByte(), com.example.bluetooth.HidKeycodeMapper.toHidUsage("Backspace"))
        assertEquals(0x3A.toByte(), com.example.bluetooth.HidKeycodeMapper.toHidUsage("F1"))

        val mod = com.example.bluetooth.HidKeycodeMapper.modifierMask(
            com.example.server.Modifiers(ctrl = true, shift = true)
        )
        assertEquals(0x03, mod)

        val upperA = com.example.bluetooth.HidKeycodeMapper.asciiToHidKey('A')
        assertEquals(Pair(0x02.toByte(), 0x04.toByte()), upperA)
        val lowerA = com.example.bluetooth.HidKeycodeMapper.asciiToHidKey('a')
        assertEquals(Pair(0x00.toByte(), 0x04.toByte()), lowerA)
        assertTrue(com.example.bluetooth.BluetoothHidBridge.COMBO_HID_DESCRIPTOR.isNotEmpty())
    }

    @Test
    fun testAppUpdateManagerHelpers() {
        assertTrue(com.example.update.AppUpdateManager.isRemoteVersionNewer("v1.3", "1.2"))
        assertTrue(com.example.update.AppUpdateManager.isRemoteVersionNewer("2.0.0", "1.9"))
        assertTrue(!com.example.update.AppUpdateManager.isRemoteVersionNewer("1.2", "1.2"))
        assertTrue(!com.example.update.AppUpdateManager.isRemoteVersionNewer("v1.1", "1.2"))

        assertEquals(
            com.example.update.UpdateSourceType.GITHUB_REPO,
            com.example.update.AppUpdateManager.parseSourceType("ahmed/touchkey")
        )
        assertEquals(
            com.example.update.UpdateSourceType.TOUCHKEY_HOST,
            com.example.update.AppUpdateManager.parseSourceType("192.168.1.15")
        )
        assertEquals(
            com.example.update.UpdateSourceType.DIRECT_APK_URL,
            com.example.update.AppUpdateManager.parseSourceType("https://example.com/touchkey.apk")
        )
        assertEquals(
            "ahmed/touchkey",
            com.example.update.AppUpdateManager.extractGithubOwnerRepo("https://github.com/ahmed/touchkey")
        )
    }
}
