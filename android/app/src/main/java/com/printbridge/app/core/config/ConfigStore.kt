package com.printbridge.app.core.config

import android.content.Context
import android.content.SharedPreferences

data class BotConfig(
    val botToken: String,
    val chatId: String,
    val senderLabel: String = "Android"
) {
    fun isValid(): Boolean {
        val tokenRegex = Regex("""^\d{6,12}:[A-Za-z0-9_-]{30,}$""")
        val chatIdRegex = Regex("""^-?\d{5,20}$""")
        return tokenRegex.matches(botToken.trim()) && chatIdRegex.matches(chatId.trim())
    }
}

class ConfigStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(config: BotConfig) {
        require(config.isValid()) { "Invalid Telegram Bot Token or Chat ID" }
        prefs.edit()
            .putString(KEY_BOT_TOKEN, config.botToken.trim())
            .putString(KEY_CHAT_ID, config.chatId.trim())
            .putString(KEY_SENDER_LABEL, config.senderLabel.trim().ifBlank { "Android" })
            .apply()
    }

    fun load(): BotConfig? {
        val token = prefs.getString(KEY_BOT_TOKEN, null)?.trim().orEmpty()
        val chatId = prefs.getString(KEY_CHAT_ID, null)?.trim().orEmpty()
        val sender = prefs.getString(KEY_SENDER_LABEL, "Android")?.trim().orEmpty()
        if (token.isEmpty() || chatId.isEmpty()) return null
        val config = BotConfig(botToken = token, chatId = chatId, senderLabel = sender)
        return if (config.isValid()) config else null
    }

    fun isConfigured(): Boolean = load() != null

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "printbridge_config"
        private const val KEY_BOT_TOKEN = "bot_token"
        private const val KEY_CHAT_ID = "chat_id"
        private const val KEY_SENDER_LABEL = "sender_label"
    }
}
