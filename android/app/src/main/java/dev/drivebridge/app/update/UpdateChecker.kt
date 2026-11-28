package dev.drivebridge.app.update

// JSON update feed checker with bilingual release notes.

import dev.drivebridge.app.BuildConfig
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val latestVersion: String,
    val downloadUrl: String,
    val notesAr: String,
    val notesEn: String,
    val hasUpdate: Boolean,
)

sealed class UpdateCheckResult {
    data class Success(val info: UpdateInfo) : UpdateCheckResult()
    data class Error(val messageAr: String, val messageEn: String) : UpdateCheckResult()
}

class UpdateChecker(private val logger: DiagnosticLogger) {

    suspend fun checkForUpdates(feedUrl: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (feedUrl.isBlank()) {
            return@withContext UpdateCheckResult.Error(
                messageAr = "رابط التحديث غير مضبوط.",
                messageEn = "Update feed URL is empty.",
            )
        }
        runCatching {
            val conn = (URL(feedUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val latest = json.optString("version", BuildConfig.VERSION_NAME).trim()
                val url = json.optString("url", "").trim()
                val notesAr = json.optString("notes_ar", "تحسينات عامة في الاستقرار.")
                val notesEn = json.optString("notes_en", "General stability improvements.")
                val hasUpdate = compareSemver(latest, BuildConfig.VERSION_NAME) > 0
                logger.i("UpdateChecker", "Checked updates: current=${BuildConfig.VERSION_NAME}, latest=$latest, hasUpdate=$hasUpdate")
                UpdateCheckResult.Success(
                    UpdateInfo(
                        latestVersion = latest,
                        downloadUrl = url,
                        notesAr = notesAr,
                        notesEn = notesEn,
                        hasUpdate = hasUpdate,
                    )
                )
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            logger.w("UpdateChecker", "Update check failed: ${err.message}")
            UpdateCheckResult.Error(
                messageAr = "تعذر فحص التحديثات: ${err.message ?: "خطأ في الشبكة"}",
                messageEn = "Unable to check updates: ${err.message ?: "Network error"}",
            )
        }
    }

    private fun compareSemver(remote: String, local: String): Int {
        val rParts = remote.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val lParts = local.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r.compareTo(l)
        }
        return 0
    }
}
