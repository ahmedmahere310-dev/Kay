package com.example.server

import android.os.Build
import android.util.Log
import com.example.input.HostCapabilities
import com.example.input.InputDispatcher
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

data class ConnectedClient(
    val id: String,
    val remoteAddress: String,
    val clientName: String,
    val connectedAt: Long = System.currentTimeMillis(),
    var isAuthenticated: Boolean = false
)

class TouchKeyWebSocketServer(
    private val wsPort: Int,
    private val inputDispatcher: InputDispatcher,
    private val getExpectedPin: () -> String,
    private val getExpectedToken: () -> String,
    private val getCapabilities: () -> HostCapabilities,
    private val onClientsChanged: (List<ConnectedClient>) -> Unit
) : WebSocketServer(InetSocketAddress(wsPort)) {

    companion object {
        private const val TAG = "TouchKeyWSServer"
    }

    private val clients = ConcurrentHashMap<WebSocket, ConnectedClient>()

    init {
        isReuseAddr = true
    }

    override fun onStart() {
        Log.i(TAG, "WebSocket server started on port $wsPort")
    }

    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        val remoteAddr = conn.remoteSocketAddress?.address?.hostAddress ?: "Unknown"
        val client = ConnectedClient(
            id = conn.hashCode().toString(),
            remoteAddress = remoteAddr,
            clientName = "Web Client ($remoteAddr)",
            isAuthenticated = false
        )
        clients[conn] = client
        inputDispatcher.log("AUTH", "New client connected", remoteAddr)
        notifyClientsChanged()
    }

    override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
        val client = clients.remove(conn)
        inputDispatcher.releaseAllHeldKeys()
        inputDispatcher.log("SYSTEM", "Client disconnected", client?.remoteAddress ?: "")
        notifyClientsChanged()
    }

    override fun onMessage(conn: WebSocket, message: String) {
        val client = clients[conn] ?: return
        val event = ProtocolParser.parse(message)

        when (event) {
            is InboundEvent.Ping -> {
                conn.send(ProtocolParser.makePong(event.timestamp))
            }
            is InboundEvent.Auth -> {
                handleAuth(conn, client, event)
            }
            else -> {
                if (!client.isAuthenticated) {
                    // Reject unauthenticated events
                    val err = ProtocolParser.makeAuthResponse(
                        success = false,
                        message = "Authentication required. Please enter PIN or scan QR code.",
                        deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                        capabilities = emptyMap()
                    )
                    conn.send(err)
                    return
                }
                inputDispatcher.dispatch(event)
            }
        }
    }

    private fun handleAuth(conn: WebSocket, client: ConnectedClient, auth: InboundEvent.Auth) {
        val expectedPin = getExpectedPin()
        val expectedToken = getExpectedToken()

        val isValid = (expectedPin.isNotBlank() && auth.pin == expectedPin) ||
                (expectedToken.isNotBlank() && auth.token == expectedToken) ||
                (expectedPin.isBlank() && expectedToken.isBlank())

        if (isValid) {
            client.isAuthenticated = true
            val updatedClient = client.copy(
                clientName = auth.clientName.ifBlank { client.clientName },
                isAuthenticated = true
            )
            clients[conn] = updatedClient

            val caps = getCapabilities()
            val resp = ProtocolParser.makeAuthResponse(
                success = true,
                message = "Authenticated successfully with host.",
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                capabilities = caps.toMap()
            )
            conn.send(resp)
            inputDispatcher.log("AUTH", "Client authenticated", updatedClient.clientName)
            notifyClientsChanged()
        } else {
            val resp = ProtocolParser.makeAuthResponse(
                success = false,
                message = "Invalid pairing PIN or session token.",
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
                capabilities = emptyMap()
            )
            conn.send(resp)
            inputDispatcher.log("AUTH", "Auth failed for client", client.remoteAddress)
        }
    }

    override fun onError(conn: WebSocket?, ex: Exception?) {
        Log.e(TAG, "WebSocket error", ex)
        if (conn != null) {
            inputDispatcher.releaseAllHeldKeys()
        }
    }

    fun disconnectClient(clientId: String) {
        val entry = clients.entries.firstOrNull { it.value.id == clientId }
        entry?.key?.close(1000, "Disconnected by host")
    }

    fun getConnectedClients(): List<ConnectedClient> {
        return clients.values.toList()
    }

    private fun notifyClientsChanged() {
        onClientsChanged(clients.values.toList())
    }
}
