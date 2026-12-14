package com.example.server

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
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
        private const val MAX_PROXY_BYTES = 4 * 1024 * 1024
        private const val MAX_REDIRECTS = 5
    }

    private var serverSocket: ServerSocket? = null
    private val isRunning = AtomicBoolean(false)
    private var executor: ExecutorService? = null
    private val serverVersion: String by lazy { computeAppVersion() }

    private fun computeAppVersion(): String {
        return try {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.lastUpdateTime}"
        } catch (_: Throwable) {
            System.currentTimeMillis().toString()
        }
    }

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
            socket.soTimeout = 15000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val out = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase()
            val fullPath = parts[1]
            val path = fullPath.substringBefore("?")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colonIdx = line.indexOf(':')
                if (colonIdx > 0) {
                    val key = line.substring(0, colonIdx).trim().lowercase()
                    val value = line.substring(colonIdx + 1).trim()
                    headers[key] = value
                }
            }

            val isHead = method == "HEAD"
            if (method == "GET" || isHead) {
                when {
                    path == "/" || path == "/index.html" -> serveAsset(out, "web/index.html", "text/html; charset=utf-8", isHead)
                    path == "/style.css" -> serveAsset(out, "web/style.css", "text/css; charset=utf-8", isHead)
                    path == "/app.js" -> serveAsset(out, "web/app.js", "application/javascript; charset=utf-8", isHead)
                    path == "/manifest.json" -> serveAsset(out, "web/manifest.json", "application/json", isHead)
                    path == "/api/status" -> serveStatus(out, isHead)
                    path == "/api/proxy" -> handleProxy(out, fullPath)
                    path == "/touchkey.apk" -> serveHostApk(out, headers["range"], isHead)
                    path.startsWith("/assets/") -> {
                        val filename = "web" + path
                        serveAsset(out, filename, getMimeType(path), isHead)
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

    private fun serveAsset(out: OutputStream, assetPath: String, mimeType: String, headOnly: Boolean = false) {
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
            if (!headOnly) {
                out.write(bytes)
            }
        } catch (e: Exception) {
            serve404(out)
        }
    }

    private fun serveStatus(out: OutputStream, headOnly: Boolean = false) {
        val json = "{\"status\":\"running\",\"wsPort\":$wsPort,\"version\":\"$serverVersion\",\"versionCode\":${BuildConfig.VERSION_CODE},\"versionName\":\"${BuildConfig.VERSION_NAME}\",\"apkUrl\":\"/touchkey.apk\"}"
        val bytes = json.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        if (!headOnly) {
            out.write(bytes)
        }
    }

    private fun serveHostApk(out: OutputStream, rangeHeader: String?, headOnly: Boolean = false) {
        try {
            val apkPath = context.applicationInfo?.sourceDir ?: run {
                serve404(out)
                return
            }
            val apkFile = File(apkPath)
            if (!apkFile.exists() || !apkFile.canRead()) {
                serve404(out)
                return
            }

            val totalLen = apkFile.length()
            var start = 0L
            var end = totalLen - 1
            var isPartial = false

            if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
                val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(",").trim()
                val dashIdx = rangeSpec.indexOf('-')
                if (dashIdx >= 0) {
                    val startStr = rangeSpec.substring(0, dashIdx).trim()
                    val endStr = rangeSpec.substring(dashIdx + 1).trim()
                    val parsedStart = startStr.toLongOrNull()
                    val parsedEnd = endStr.toLongOrNull()
                    if (parsedStart != null) {
                        start = parsedStart.coerceIn(0L, totalLen - 1)
                        end = (parsedEnd ?: (totalLen - 1)).coerceIn(start, totalLen - 1)
                        isPartial = true
                    }
                }
            }

            val contentLen = (end - start + 1).coerceAtLeast(0L)
            val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"
            val rangeRespHeader = if (isPartial) "Content-Range: bytes $start-$end/$totalLen\r\n" else ""

            val headers = statusLine +
                    "Content-Type: application/vnd.android.package-archive\r\n" +
                    "Content-Disposition: attachment; filename=\"touchkey-wireless.apk\"\r\n" +
                    "Accept-Ranges: bytes\r\n" +
                    rangeRespHeader +
                    "Content-Length: $contentLen\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Cache-Control: no-cache\r\n" +
                    "Connection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.UTF_8))

            if (!headOnly && contentLen > 0L) {
                FileInputStream(apkFile).use { fis ->
                    if (start > 0L) {
                        var toSkip = start
                        while (toSkip > 0L) {
                            val skipped = fis.skip(toSkip)
                            if (skipped <= 0L) break
                            toSkip -= skipped
                        }
                    }
                    val buffer = ByteArray(16 * 1024)
                    var remaining = contentLen
                    while (remaining > 0L) {
                        val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                        val read = fis.read(buffer, 0, toRead)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to serve APK", e)
            serve404(out)
        }
    }

    /**
     * Lightweight local compatibility proxy so websites with X-Frame-Options can render
     * inside the side-by-side browser pane next to the keyboard. Blocks private/local SSRF targets.
     */
    private fun handleProxy(out: OutputStream, fullPath: String) {
        val query = fullPath.substringAfter("?", "")
        val rawUrlParam = query.split("&")
            .firstOrNull { it.startsWith("url=") }
            ?.substringAfter("url=")
            ?.let {
                try {
                    URLDecoder.decode(it, "UTF-8")
                } catch (_: Throwable) {
                    ""
                }
            } ?: ""

        if (rawUrlParam.isBlank()) {
            serveProxyError(out, 400, "Missing URL parameter.")
            return
        }

        val normalizedUrl = if (rawUrlParam.startsWith("http://", true) || rawUrlParam.startsWith("https://", true)) {
            rawUrlParam
        } else {
            "https://$rawUrlParam"
        }

        try {
            var currentUrl = URL(normalizedUrl)
            var conn: HttpURLConnection? = null
            var hops = 0

            while (hops < MAX_REDIRECTS) {
                if (!isSafePublicHttpUrl(currentUrl)) {
                    serveProxyError(out, 403, "Blocked local/private network target.")
                    return
                }
                conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 9000
                    readTimeout = 10000
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 10; Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                    )
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                }

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) break
                    currentUrl = URL(currentUrl, location)
                    hops++
                    continue
                }
                break
            }

            if (conn == null) {
                serveProxyError(out, 502, "Could not connect to target site.")
                return
            }

            val statusCode = conn.responseCode
            val contentType = conn.contentType ?: "text/html; charset=utf-8"
            val stream = if (statusCode >= 400) conn.errorStream ?: conn.inputStream else conn.inputStream
            val bodyBytes = readLimitedBytes(stream, MAX_PROXY_BYTES)
            conn.disconnect()

            val finalBytes = if (contentType.contains("text/html", ignoreCase = true)) {
                val html = bodyBytes.toString(Charsets.UTF_8)
                val baseHref = "${currentUrl.protocol}://${currentUrl.authority}/"
                val baseTag = "<base href=\"$baseHref\">"
                val rewritten = if (html.contains("<head>", ignoreCase = true)) {
                    html.replaceFirst(Regex("(?i)<head>"), "<head>$baseTag")
                } else {
                    "$baseTag$html"
                }
                rewritten.toByteArray(Charsets.UTF_8)
            } else {
                bodyBytes
            }

            val headers = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: $contentType\r\n" +
                    "Content-Length: ${finalBytes.size}\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"

            out.write(headers.toByteArray(Charsets.UTF_8))
            out.write(finalBytes)
        } catch (e: Exception) {
            serveProxyError(out, 502, "Failed to load site (${e.message ?: "Network error"}). Try opening in a browser tab.")
        }
    }

    private fun isSafePublicHttpUrl(url: URL): Boolean {
        val protocol = url.protocol.lowercase()
        if (protocol != "http" && protocol != "https") return false
        val host = url.host?.lowercase() ?: return false
        if (host.isBlank() || host == "localhost" || host.endsWith(".local")) return false

        return try {
            val addresses = InetAddress.getAllByName(host)
            addresses.all { addr ->
                !addr.isAnyLocalAddress &&
                    !addr.isLoopbackAddress &&
                    !addr.isLinkLocalAddress &&
                    !addr.isSiteLocalAddress &&
                    !addr.isMulticastAddress
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readLimitedBytes(stream: InputStream?, maxBytes: Int): ByteArray {
        if (stream == null) return ByteArray(0)
        val bis = BufferedInputStream(stream)
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        var read: Int
        while (bis.read(buf).also { read = it } != -1) {
            val allowed = minOf(read, maxBytes - total)
            if (allowed > 0) {
                baos.write(buf, 0, allowed)
                total += allowed
            }
            if (total >= maxBytes) break
        }
        return baos.toByteArray()
    }

    private fun serveProxyError(out: OutputStream, status: Int, message: String) {
        val escaped = message.replace("<", "&lt;").replace(">", "&gt;")
        val html = """
            <!DOCTYPE html>
            <html><body style="background:#0f141e;color:#e2e8f0;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;text-align:center;padding:20px;">
            <div>
              <h3 style="color:#4deeea;margin-bottom:8px;">TouchKey Side Browser</h3>
              <p style="color:#94a3b8;font-size:14px;">$escaped</p>
            </div>
            </body></html>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status Error\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${html.size}\r\n" +
                "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(html)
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
