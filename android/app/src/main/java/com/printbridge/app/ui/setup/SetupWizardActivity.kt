package com.printbridge.app.ui.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.printbridge.app.core.config.BotConfig
import com.printbridge.app.core.config.ConfigStore
import com.printbridge.app.core.config.QrConfigCodec
import com.printbridge.app.transport.TelegramTransport
import com.printbridge.app.ui.print.MainPrintActivity
import kotlinx.coroutines.launch

class SetupWizardActivity : AppCompatActivity() {

    private lateinit var configStore: ConfigStore
    private lateinit var transport: TelegramTransport

    private lateinit var statusText: TextView
    private lateinit var tokenInput: EditText
    private lateinit var chatIdInput: EditText
    private lateinit var senderInput: EditText
    private lateinit var qrInput: EditText
    private lateinit var guideCard: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configStore = ConfigStore(this)
        transport = TelegramTransport()

        val root = ScrollView(this).apply {
            setPadding(40, 40, 40, 40)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(layout)
        setContentView(root)

        val title = TextView(this).apply {
            text = "PrintBridge — Setup Wizard"
            textSize = 22f
        }
        layout.addView(title)

        guideCard = TextView(this).apply {
            text = buildNewSetupGuide()
            setPadding(0, 20, 0, 20)
        }
        layout.addView(guideCard)

        val btnNewSetup = Button(this).apply { text = "1. New Setup (Guide + Test)" }
        val btnManual = Button(this).apply { text = "2. Manual Entry" }
        val btnScanQr = Button(this).apply { text = "3. Import / Read QR Code" }

        layout.addView(btnNewSetup)
        layout.addView(btnManual)
        layout.addView(btnScanQr)

        tokenInput = EditText(this).apply {
            hint = "Bot Token (e.g. 123456:ABCdef...)"
        }
        chatIdInput = EditText(this).apply {
            hint = "Chat ID (e.g. -1001234567890)"
        }
        senderInput = EditText(this).apply {
            hint = "Sender Label (e.g. Sabour / Family)"
            setText("Sabour")
        }

        layout.addView(tokenInput)
        layout.addView(chatIdInput)
        layout.addView(senderInput)

        val btnTestAndSave = Button(this).apply { text = "Test Connection & Save" }
        val btnShareQrPayload = Button(this).apply { text = "Generate & Share QR Payload for Family" }
        layout.addView(btnTestAndSave)
        layout.addView(btnShareQrPayload)

        qrInput = EditText(this).apply {
            hint = "Paste scanned QR payload here (or integrate camera QR scanner)"
        }
        val btnApplyQr = Button(this).apply { text = "Apply QR Payload" }
        layout.addView(qrInput)
        layout.addView(btnApplyQr)

        statusText = TextView(this).apply {
            setPadding(0, 24, 0, 0)
            text = "Choose a setup mode to begin."
        }
        layout.addView(statusText)

        // تحميل إعداد حالي إن وجد لتسهيل التعديل أو مشاركة الـ QR
        configStore.load()?.let { existing ->
            tokenInput.setText(existing.botToken)
            chatIdInput.setText(existing.chatId)
            senderInput.setText(existing.senderLabel)
        }

        btnNewSetup.setOnClickListener {
            guideCard.text = buildNewSetupGuide()
            statusText.text = "Follow the guide, enter Token & Chat ID, then test."
        }

        btnManual.setOnClickListener {
            guideCard.text = "Manual Entry: Enter your existing Telegram Bot Token and target Chat ID."
            statusText.text = "Ready for manual entry."
        }

        btnScanQr.setOnClickListener {
            guideCard.text = "QR Import: Paste QR code content below (can be paired with ML Kit / ZXing scanner)."
            statusText.text = "Paste or scan QR payload and tap Apply QR Payload."
        }

        btnTestAndSave.setOnClickListener {
            val config = BotConfig(
                botToken = tokenInput.text.toString().trim(),
                chatId = chatIdInput.text.toString().trim(),
                senderLabel = senderInput.text.toString().trim().ifBlank { "Android" }
            )
            if (!config.isValid()) {
                statusText.text = "Invalid Bot Token or Chat ID format."
                return@setOnClickListener
            }

            statusText.text = "Testing connection..."
            lifecycleScope.launch {
                val res = transport.testConnection(config)
                res.fold(
                    onSuccess = { info ->
                        configStore.save(config)
                        statusText.text = "Saved! $info"
                        openMainPrintScreen()
                    },
                    onFailure = { err ->
                        statusText.text = "Connection failed: ${err.message}"
                    }
                )
            }
        }

        btnShareQrPayload.setOnClickListener {
            val config = BotConfig(
                botToken = tokenInput.text.toString().trim(),
                chatId = chatIdInput.text.toString().trim(),
                senderLabel = senderInput.text.toString().trim().ifBlank { "Family" }
            )
            if (!config.isValid()) {
                statusText.text = "Enter valid Token & Chat ID first to generate QR payload."
                return@setOnClickListener
            }
            configStore.save(config)
            val encoded = QrConfigCodec.encode(config)

            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("PrintBridge QR Payload", encoded))

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, encoded)
            }
            startActivity(Intent.createChooser(shareIntent, "Share PrintBridge Config"))
            statusText.text = "QR payload generated & copied. Render it as QR image to share with family."
        }

        btnApplyQr.setOnClickListener {
            val rawQr = qrInput.text.toString().trim()
            val decoded = QrConfigCodec.decode(rawQr)
            decoded.fold(
                onSuccess = { config ->
                    tokenInput.setText(config.botToken)
                    chatIdInput.setText(config.chatId)
                    senderInput.setText(config.senderLabel)
                    statusText.text = "QR decoded. Testing connection..."
                    lifecycleScope.launch {
                        val testRes = transport.testConnection(config)
                        testRes.fold(
                            onSuccess = { info ->
                                configStore.save(config)
                                statusText.text = "QR applied & saved! $info"
                                openMainPrintScreen()
                            },
                            onFailure = { err ->
                                statusText.text = "QR valid, but connection failed: ${err.message}"
                            }
                        )
                    }
                },
                onFailure = { err ->
                    statusText.text = "Invalid QR payload: ${err.message}"
                }
            )
        }
    }

    private fun buildNewSetupGuide(): String {
        return """
            1. Open Telegram -> search @BotFather -> send /newbot -> copy Bot Token.
            2. Create a private group/channel, add your bot as Admin, and get Chat ID.
            3. Enter both below, tap 'Test Connection & Save', or share QR with family.
        """.trimIndent()
    }

    private fun openMainPrintScreen() {
        startActivity(Intent(this, MainPrintActivity::class.java))
        finish()
    }
}
