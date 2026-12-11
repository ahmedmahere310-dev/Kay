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
    }

    @Test
    fun testNetworkUtilsBuildUrl() {
        val url = NetworkUtils.buildServerUrl("192.168.1.10", 8080, "abc123")
        assertEquals("http://192.168.1.10:8080/?token=abc123", url)

        val plainUrl = NetworkUtils.buildServerUrl("192.168.1.10", 8080, null)
        assertEquals("http://192.168.1.10:8080", plainUrl)
    }
}
