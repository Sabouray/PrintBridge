package com.printbridge.app.core.config

import android.util.Base64
import org.json.JSONObject

object QrConfigCodec {

    private const val PAYLOAD_VERSION = 1

    fun encode(config: BotConfig): String {
        require(config.isValid()) { "Cannot encode invalid BotConfig" }
        val json = JSONObject().apply {
            put("v", PAYLOAD_VERSION)
            put("bot_token", config.botToken.trim())
            put("chat_id", config.chatId.trim())
            put("sender", config.senderLabel.trim().ifBlank { "Family" })
        }
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP)
    }

    fun decode(rawQrValue: String): Result<BotConfig> {
        return runCatching {
            val cleaned = rawQrValue.trim()
            require(cleaned.isNotEmpty()) { "Empty QR payload" }

            val decodedBytes = Base64.decode(cleaned, Base64.URL_SAFE or Base64.DEFAULT)
            val json = JSONObject(String(decodedBytes, Charsets.UTF_8))

            val version = json.optInt("v", -1)
            require(version == PAYLOAD_VERSION) { "Unsupported QR config version" }

            val botToken = json.optString("bot_token", "").trim()
            val chatId = json.optString("chat_id", "").trim()
            val sender = json.optString("sender", "Family").trim().ifBlank { "Family" }

            val config = BotConfig(
                botToken = botToken,
                chatId = chatId,
                senderLabel = sender
            )
            require(config.isValid()) { "Invalid configuration inside QR payload" }
            config
        }
    }
}
