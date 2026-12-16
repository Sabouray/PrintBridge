package com.printbridge.app.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val downloadUrl: String,
    val notes: String = ""
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val reason: String) : UpdateCheckResult
}

class UpdateChecker(
    private val manifestUrl: String
) {
    suspend fun check(currentVersionCode: Int): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (manifestUrl.isBlank()) {
            return@withContext UpdateCheckResult.Failed("Update manifest URL is blank")
        }

        return@withContext try {
            val connection = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
            }

            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    UpdateCheckResult.Failed("HTTP $code")
                } else {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val latestCode = json.optInt("version_code", -1)
                    val latestName = json.optString("version_name", "")
                    val url = json.optString("download_url", "")
                    val notes = json.optString("notes", "")

                    if (latestCode > currentVersionCode && url.isNotBlank()) {
                        UpdateCheckResult.UpdateAvailable(
                            UpdateInfo(
                                latestVersionCode = latestCode,
                                latestVersionName = latestName,
                                downloadUrl = url,
                                notes = notes
                            )
                        )
                    } else {
                        UpdateCheckResult.UpToDate
                    }
                }
            } finally {
                connection.disconnect()
            }
        } catch (ex: Exception) {
            UpdateCheckResult.Failed(ex.message ?: "Network error")
        }
    }
}
