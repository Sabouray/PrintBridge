package com.printbridge.app.transport

import com.printbridge.app.core.config.BotConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class TelegramTransport {

    suspend fun testConnection(config: BotConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isValid()) { "Invalid Bot Token or Chat ID format" }
            val endpoint = "https://api.telegram.org/bot${config.botToken.trim()}/getMe"
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
            }

            try {
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

                val json = JSONObject(body)
                require(code in 200..299 && json.optBoolean("ok", false)) {
                    json.optString("description", "Telegram getMe failed (HTTP $code)")
                }
                val botName = json.optJSONObject("result")?.optString("username", "bot") ?: "bot"
                "Connected to @$botName"
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun sendPdfJob(
        config: BotConfig,
        pdfFile: File,
        copies: Int,
        originalFileName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isValid()) { "Bot configuration is not valid" }
            require(pdfFile.exists() && pdfFile.length() > 0L) { "PDF file does not exist or is empty" }
            require(copies in 1..99) { "Copies must be between 1 and 99" }

            val captionPayload = JSONObject().apply {
                put("app", "PrintBridge")
                put("copies", copies)
                put("file_name", originalFileName)
                put("sender", config.senderLabel)
            }.toString()

            val boundary = "----PrintBridgeBoundary${UUID.randomUUID()}"
            val lineEnd = "\r\n"
            val twoHyphens = "--"

            val endpoint = "https://api.telegram.org/bot${config.botToken.trim()}/sendDocument"
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                doInput = true
                doOutput = true
                useCaches = false
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 20000
                setRequestProperty("Connection", "Keep-Alive")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            try {
                DataOutputStream(connection.outputStream).use { dos ->
                    writeFormField(dos, boundary, lineEnd, twoHyphens, "chat_id", config.chatId.trim())
                    writeFormField(dos, boundary, lineEnd, twoHyphens, "caption", captionPayload)

                    // حقل الملف
                    dos.writeBytes(twoHyphens + boundary + lineEnd)
                    dos.writeBytes(
                        "Content-Disposition: form-data; name=\"document\"; filename=\"${pdfFile.name}\"$lineEnd"
                    )
                    dos.writeBytes("Content-Type: application/pdf$lineEnd")
                    dos.writeBytes(lineEnd)

                    FileInputStream(pdfFile).use { fis ->
                        val buffer = ByteArray(8192)
                        var read: Int
                        while (fis.read(buffer).also { read = it } != -1) {
                            dos.write(buffer, 0, read)
                        }
                    }

                    dos.writeBytes(lineEnd)
                    dos.writeBytes(twoHyphens + boundary + twoHyphens + lineEnd)
                    dos.flush()
                }

                val code = connection.responseCode
                val responseText = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

                val json = JSONObject(responseText)
                require(code in 200..299 && json.optBoolean("ok", false)) {
                    json.optString("description", "Telegram sendDocument failed (HTTP $code)")
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun writeFormField(
        dos: DataOutputStream,
        boundary: String,
        lineEnd: String,
        twoHyphens: String,
        name: String,
        value: String
    ) {
        dos.writeBytes(twoHyphens + boundary + lineEnd)
        dos.writeBytes("Content-Disposition: form-data; name=\"$name\"$lineEnd")
        dos.writeBytes("Content-Type: text/plain; charset=UTF-8$lineEnd")
        dos.writeBytes(lineEnd)
        dos.write(value.toByteArray(Charsets.UTF_8))
        dos.writeBytes(lineEnd)
    }
}
