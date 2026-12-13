package com.example.server

import org.json.JSONObject

sealed class InboundEvent {
    data class Auth(val pin: String, val token: String, val clientName: String) : InboundEvent()
    data class KeyDown(val code: String, val key: String, val modifiers: Modifiers) : InboundEvent()
    data class KeyUp(val code: String, val key: String, val modifiers: Modifiers) : InboundEvent()
    data class TextInput(val text: String) : InboundEvent()
    data class MouseMove(val dx: Float, val dy: Float, val pointerCount: Int) : InboundEvent()
    data class MouseClick(val button: String, val action: String) : InboundEvent()
    data class MouseScroll(val dx: Float, val dy: Float) : InboundEvent()
    data class TouchbarAction(val action: String) : InboundEvent()
    data class OpenUrl(val url: String) : InboundEvent()
    data class Ping(val timestamp: Long) : InboundEvent()
    data object ReleaseAllKeys : InboundEvent()
    data class Unknown(val raw: String) : InboundEvent()
}

data class Modifiers(
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val meta: Boolean = false
)

object ProtocolParser {

    fun parse(message: String): InboundEvent {
        return try {
            val json = JSONObject(message)
            val type = json.optString("type")
            if (type.isNotBlank()) {
                when (type) {
                    "auth" -> InboundEvent.Auth(
                        pin = json.optString("pin", ""),
                        token = json.optString("token", ""),
                        clientName = json.optString("clientName", "Browser Client")
                    )
                    "key_down" -> InboundEvent.KeyDown(
                        code = json.optString("code", ""),
                        key = json.optString("key", ""),
                        modifiers = parseModifiers(json.optJSONObject("modifiers"))
                    )
                    "key_up" -> InboundEvent.KeyUp(
                        code = json.optString("code", ""),
                        key = json.optString("key", ""),
                        modifiers = parseModifiers(json.optJSONObject("modifiers"))
                    )
                    "text_input" -> InboundEvent.TextInput(
                        text = json.optString("text", "")
                    )
                    "mouse_move" -> InboundEvent.MouseMove(
                        dx = json.optDouble("dx", 0.0).toFloat(),
                        dy = json.optDouble("dy", 0.0).toFloat(),
                        pointerCount = json.optInt("pointers", 1)
                    )
                    "mouse_click" -> InboundEvent.MouseClick(
                        button = json.optString("button", "left"),
                        action = json.optString("action", "click")
                    )
                    "mouse_scroll" -> InboundEvent.MouseScroll(
                        dx = json.optDouble("dx", 0.0).toFloat(),
                        dy = json.optDouble("dy", 0.0).toFloat()
                    )
                    "touchbar" -> InboundEvent.TouchbarAction(
                        action = json.optString("action", "")
                    )
                    "open_url" -> InboundEvent.OpenUrl(
                        url = json.optString("url", "")
                    )
                    "ping" -> InboundEvent.Ping(
                        timestamp = json.optLong("timestamp", System.currentTimeMillis())
                    )
                    "release_all" -> InboundEvent.ReleaseAllKeys
                    else -> InboundEvent.Unknown(message)
                }
            } else {
                fallbackParse(message)
            }
        } catch (e: Throwable) {
            fallbackParse(message)
        }
    }

    private fun parseModifiers(json: JSONObject?): Modifiers {
        if (json == null) return Modifiers()
        return Modifiers(
            ctrl = json.optBoolean("ctrl", false),
            alt = json.optBoolean("alt", false),
            shift = json.optBoolean("shift", false),
            meta = json.optBoolean("meta", false)
        )
    }

    private fun fallbackParse(message: String): InboundEvent {
        return try {
            val type = extractRegex(message, "\"type\"\\s*:\\s*\"([^\"]+)\"")
            when (type) {
                "key_down" -> {
                    val code = extractRegex(message, "\"code\"\\s*:\\s*\"([^\"]+)\"")
                    val key = extractRegex(message, "\"key\"\\s*:\\s*\"([^\"]+)\"")
                    val ctrl = message.contains("\"ctrl\":true")
                    val alt = message.contains("\"alt\":true")
                    val shift = message.contains("\"shift\":true")
                    val meta = message.contains("\"meta\":true")
                    InboundEvent.KeyDown(code, key, Modifiers(ctrl, alt, shift, meta))
                }
                "key_up" -> {
                    val code = extractRegex(message, "\"code\"\\s*:\\s*\"([^\"]+)\"")
                    val key = extractRegex(message, "\"key\"\\s*:\\s*\"([^\"]+)\"")
                    InboundEvent.KeyUp(code, key, Modifiers())
                }
                "mouse_move" -> {
                    val dx = extractRegex(message, "\"dx\"\\s*:\\s*([0-9.-]+)").toFloatOrNull() ?: 0f
                    val dy = extractRegex(message, "\"dy\"\\s*:\\s*([0-9.-]+)").toFloatOrNull() ?: 0f
                    InboundEvent.MouseMove(dx, dy, 1)
                }
                "mouse_click" -> {
                    val button = extractRegex(message, "\"button\"\\s*:\\s*\"([^\"]+)\"")
                    val action = extractRegex(message, "\"action\"\\s*:\\s*\"([^\"]+)\"")
                    InboundEvent.MouseClick(button.ifBlank { "left" }, action.ifBlank { "click" })
                }
                "touchbar" -> {
                    val action = extractRegex(message, "\"action\"\\s*:\\s*\"([^\"]+)\"")
                    InboundEvent.TouchbarAction(action)
                }
                "open_url" -> {
                    val url = extractRegex(message, "\"url\"\\s*:\\s*\"([^\"]+)\"")
                    InboundEvent.OpenUrl(url)
                }
                "release_all" -> InboundEvent.ReleaseAllKeys
                else -> InboundEvent.Unknown(message)
            }
        } catch (e: Exception) {
            InboundEvent.Unknown(message)
        }
    }

    private fun extractRegex(input: String, pattern: String): String {
        val match = Regex(pattern).find(input)
        return match?.groupValues?.getOrNull(1) ?: ""
    }

    fun makeAuthResponse(success: Boolean, message: String, deviceName: String, capabilities: Map<String, Boolean>): String {
        val root = JSONObject()
        root.put("type", "auth_response")
        root.put("success", success)
        root.put("message", message)
        root.put("deviceName", deviceName)
        val capsObj = JSONObject()
        capabilities.forEach { (k, v) -> capsObj.put(k, v) }
        root.put("capabilities", capsObj)
        return root.toString()
    }

    fun makePong(timestamp: Long): String {
        val root = JSONObject()
        root.put("type", "pong")
        root.put("timestamp", timestamp)
        return root.toString()
    }

    fun makeStatusUpdate(status: String, connectedClients: Int): String {
        val root = JSONObject()
        root.put("type", "status")
        root.put("status", status)
        root.put("clients", connectedClients)
        return root.toString()
    }
}
