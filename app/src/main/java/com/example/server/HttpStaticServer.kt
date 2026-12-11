package com.example.server

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class HttpStaticServer(
    private val context: Context,
    private val port: Int = 8080,
    private val wsPort: Int = 8081
) {

    companion object {
        private const val TAG = "HttpStaticServer"
    }

    private var serverSocket: ServerSocket? = null
    private val isRunning = AtomicBoolean(false)
    private var executor: ExecutorService? = null

    fun start() {
        if (isRunning.get()) return

        try {
            serverSocket = ServerSocket(port).apply {
                reuseAddress = true
            }
            isRunning.set(true)
            executor = Executors.newCachedThreadPool()

            executor?.execute {
                Log.i(TAG, "HTTP Server listening on port $port")
                while (isRunning.get()) {
                    try {
                        val client = serverSocket?.accept() ?: break
                        executor?.execute { handleClient(client) }
                    } catch (e: Exception) {
                        if (!isRunning.get()) break
                        Log.e(TAG, "Error accepting client", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start HTTP server on port $port", e)
            isRunning.set(false)
        }
    }

    fun stop() {
        isRunning.set(false)
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing server socket", e)
        }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
        Log.i(TAG, "HTTP Server stopped")
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val out = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0]
            val fullPath = parts[1]
            val path = fullPath.substringBefore("?")

            if (method.equals("GET", ignoreCase = true)) {
                when {
                    path == "/" || path == "/index.html" -> serveAsset(out, "web/index.html", "text/html; charset=utf-8")
                    path == "/style.css" -> serveAsset(out, "web/style.css", "text/css; charset=utf-8")
                    path == "/app.js" -> serveAsset(out, "web/app.js", "application/javascript; charset=utf-8")
                    path == "/manifest.json" -> serveAsset(out, "web/manifest.json", "application/json")
                    path == "/api/status" -> serveStatus(out)
                    path.startsWith("/assets/") -> {
                        val filename = "web" + path
                        serveAsset(out, filename, getMimeType(path))
                    }
                    else -> serve404(out)
                }
            } else {
                serve404(out)
            }
            out.flush()
        } catch (e: Exception) {
            // Socket errors during client disconnect are normal
        } finally {
            try {
                socket.close()
            } catch (ignored: Exception) {}
        }
    }

    private fun serveAsset(out: OutputStream, assetPath: String, mimeType: String) {
        try {
            val inputStream: InputStream = context.assets.open(assetPath)
            val bytes = inputStream.readBytes()
            inputStream.close()

            val headers = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: $mimeType\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                    "Connection: close\r\n\r\n"

            out.write(headers.toByteArray(Charsets.UTF_8))
            out.write(bytes)
        } catch (e: Exception) {
            serve404(out)
        }
    }

    private fun serveStatus(out: OutputStream) {
        val json = "{\"status\":\"running\",\"wsPort\":$wsPort}"
        val bytes = json.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
    }

    private fun serve404(out: OutputStream) {
        val body = "<h1>404 Not Found</h1>"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 404 Not Found\r\n" +
                "Content-Type: text/html\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
    }

    private fun getMimeType(path: String): String {
        return when {
            path.endsWith(".html") -> "text/html; charset=utf-8"
            path.endsWith(".css") -> "text/css; charset=utf-8"
            path.endsWith(".js") -> "application/javascript; charset=utf-8"
            path.endsWith(".json") -> "application/json"
            path.endsWith(".svg") -> "image/svg+xml"
            path.endsWith(".png") -> "image/png"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            path.endsWith(".ico") -> "image/x-icon"
            else -> "application/octet-stream"
        }
    }
}
