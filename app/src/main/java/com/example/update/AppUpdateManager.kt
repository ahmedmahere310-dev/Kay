package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateCheckResult {
    data class UpdateAvailable(
        val versionName: String,
        val downloadUrl: String,
        val releaseNotes: String = "",
        val sourceLabel: String = ""
    ) : UpdateCheckResult()

    data class UpToDate(
        val currentVersion: String,
        val message: String
    ) : UpdateCheckResult()

    data class ReadyDirectUrl(
        val downloadUrl: String,
        val sizeText: String = ""
    ) : UpdateCheckResult()

    data class Error(val message: String) : UpdateCheckResult()
}

enum class UpdateSourceType {
    GITHUB_REPO,
    TOUCHKEY_HOST,
    DIRECT_APK_URL,
    EMPTY
}

class AppUpdateManager(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "touchkey_update_prefs"
        private const val KEY_SOURCE = "update_source"

        fun parseSourceType(rawInput: String): UpdateSourceType {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return UpdateSourceType.EMPTY

            if (trimmed.endsWith(".apk", ignoreCase = true) ||
                trimmed.contains("/touchkey.apk", ignoreCase = true)
            ) {
                return UpdateSourceType.DIRECT_APK_URL
            }

            if (trimmed.contains("github.com/", ignoreCase = true) ||
                (!trimmed.contains("://") &&
                    !trimmed.contains(".") &&
                    trimmed.count { it == '/' } == 1 &&
                    !trimmed.contains(" "))
            ) {
                return UpdateSourceType.GITHUB_REPO
            }

            if (Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d+)?(/.*)?$""").matches(trimmed) ||
                trimmed.contains(":8080")
            ) {
                return UpdateSourceType.TOUCHKEY_HOST
            }

            return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                UpdateSourceType.DIRECT_APK_URL
            } else {
                UpdateSourceType.TOUCHKEY_HOST
            }
        }

        fun extractGithubOwnerRepo(rawInput: String): String? {
            val cleaned = rawInput.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("www.")
                .removePrefix("github.com/")
                .trim('/')
            val parts = cleaned.split("/")
            if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                return "${parts[0]}/${parts[1]}"
            }
            return null
        }

        fun normalizeHostBaseUrl(rawInput: String): String {
            val trimmed = rawInput.trim().trimEnd('/')
            val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "http://$trimmed"
            }
            val uri = Uri.parse(withScheme)
            val port = if (uri.port > 0) uri.port else 8080
            val host = uri.host ?: trimmed.substringAfter("://").substringBefore(":").substringBefore("/")
            val scheme = uri.scheme ?: "http"
            return "$scheme://$host:$port"
        }

        fun isRemoteVersionNewer(remoteVersion: String, currentVersion: String): Boolean {
            val remoteParts = remoteVersion.trim().removePrefix("v").removePrefix("V")
                .substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
            val currentParts = currentVersion.trim().removePrefix("v").removePrefix("V")
                .substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
            if (remoteParts.isEmpty() || currentParts.isEmpty()) {
                return remoteVersion.trim() != currentVersion.trim() && remoteVersion.isNotBlank()
            }
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSavedSource(): String {
        return prefs.getString(KEY_SOURCE, "") ?: ""
    }

    fun saveSource(source: String) {
        prefs.edit().putString(KEY_SOURCE, source.trim()).apply()
    }

    fun currentVersionLabel(): String {
        return "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
    }

    suspend fun checkForUpdate(rawInput: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return@withContext UpdateCheckResult.Error(
                "أدخل مستودع GitHub (مثال: user/TouchKey) أو IP جهاز TouchKey آخر أو رابط APK مباشر."
            )
        }
        saveSource(trimmed)

        when (parseSourceType(trimmed)) {
            UpdateSourceType.GITHUB_REPO -> checkGithubRelease(trimmed)
            UpdateSourceType.TOUCHKEY_HOST -> checkTouchKeyHost(trimmed)
            UpdateSourceType.DIRECT_APK_URL -> checkDirectApkUrl(trimmed)
            UpdateSourceType.EMPTY -> UpdateCheckResult.Error("مصدر التحديث غير صالح.")
        }
    }

    private fun checkGithubRelease(rawInput: String): UpdateCheckResult {
        val ownerRepo = extractGithubOwnerRepo(rawInput)
            ?: return UpdateCheckResult.Error("صيغة GitHub غير صحيحة. استخدم: owner/repo")

        val apiUrl = "https://api.github.com/repos/$ownerRepo/releases/latest"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TouchKey-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == 404) {
                return UpdateCheckResult.Error("لا يوجد Release منشور على GitHub ($ownerRepo) حتى الآن.")
            }
            if (code !in 200..299) {
                return UpdateCheckResult.Error("فشل الاتصال بـ GitHub (HTTP $code)")
            }

            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "").ifBlank { json.optString("name", "") }
            val notes = json.optString("body", "").take(300)
            val htmlUrl = json.optString("html_url", "https://github.com/$ownerRepo/releases/latest")

            var apkDownloadUrl = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkDownloadUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }
            }

            val targetUrl = apkDownloadUrl.ifBlank { htmlUrl }
            if (isRemoteVersionNewer(tagName, BuildConfig.VERSION_NAME)) {
                UpdateCheckResult.UpdateAvailable(
                    versionName = tagName,
                    downloadUrl = targetUrl,
                    releaseNotes = notes,
                    sourceLabel = "GitHub: $ownerRepo"
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = BuildConfig.VERSION_NAME,
                    message = "تطبيقك محدث بالفعل (${currentVersionLabel()}) — آخر إصدار على GitHub هو $tagName."
                )
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("تعذر فحص GitHub: ${e.message ?: "تحقق من الإنترنت"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun checkTouchKeyHost(rawInput: String): UpdateCheckResult {
        val baseUrl = normalizeHostBaseUrl(rawInput)
        val statusUrl = "$baseUrl/api/status"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(statusUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return UpdateCheckResult.Error("تعذر الوصول للجهاز الآخر على $baseUrl (HTTP $code)")
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val json = JSONObject(body)
            val remoteCode = json.optInt("versionCode", 0)
            val remoteName = json.optString("versionName", "")
            val apkPath = json.optString("apkUrl", "/touchkey.apk")
            val downloadUrl = if (apkPath.startsWith("http")) apkPath else "$baseUrl$apkPath"

            when {
                remoteCode > BuildConfig.VERSION_CODE -> {
                    UpdateCheckResult.UpdateAvailable(
                        versionName = "v${remoteName.ifBlank { "?" }} (Build $remoteCode)",
                        downloadUrl = downloadUrl,
                        releaseNotes = "نسخة أحدث متاحة على شبكة الواي فاي ($baseUrl)",
                        sourceLabel = "TouchKey Wi-Fi Host"
                    )
                }
                remoteCode > 0 && remoteCode == BuildConfig.VERSION_CODE -> {
                    UpdateCheckResult.UpToDate(
                        currentVersion = BuildConfig.VERSION_NAME,
                        message = "الجهاز الآخر يحمل نفس النسخة الحالية (${currentVersionLabel()})."
                    )
                }
                else -> {
                    UpdateCheckResult.ReadyDirectUrl(
                        downloadUrl = downloadUrl,
                        sizeText = "نسخة الجهاز الآخر متاحة للتحميل المباشر"
                    )
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("تعذر الاتصال بـ $baseUrl: تأكد أن التطبيق يعمل على الجهاز الآخر وعلى نفس الشبكة.")
        } finally {
            conn?.disconnect()
        }
    }

    private fun checkDirectApkUrl(rawInput: String): UpdateCheckResult {
        val normalized = if (rawInput.startsWith("http://", true) || rawInput.startsWith("https://", true)) {
            rawInput
        } else {
            "https://$rawInput"
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(normalized).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = true
                connectTimeout = 6000
                readTimeout = 6000
            }
            val code = conn.responseCode
            if (code !in 200..399) {
                return UpdateCheckResult.Error("الرابط لا يستجيب (HTTP $code)")
            }
            val len = conn.contentLengthLong
            val mbText = if (len > 0) String.format("%.1f MB", len / (1024.0 * 1024.0)) else ""
            UpdateCheckResult.ReadyDirectUrl(
                downloadUrl = normalized,
                sizeText = if (mbText.isNotEmpty()) "ملف التحديث جاهز ($mbText)" else "رابط التحديث جاهز"
            )
        } catch (e: Exception) {
            UpdateCheckResult.Error("تعذر فحص الرابط: ${e.message ?: "خطأ في الشبكة"}")
        } finally {
            conn?.disconnect()
        }
    }

    fun openUpdateInBrowser(url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
