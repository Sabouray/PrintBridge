package com.printbridge.app.ui.print

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.printbridge.app.core.config.ConfigStore
import com.printbridge.app.core.model.PrintJob
import com.printbridge.app.core.update.UpdateCheckResult
import com.printbridge.app.core.update.UpdateChecker
import com.printbridge.app.pdf.PdfConverter
import com.printbridge.app.transport.TelegramTransport
import com.printbridge.app.ui.setup.SetupWizardActivity
import kotlinx.coroutines.launch

class MainPrintActivity : AppCompatActivity() {

    private lateinit var configStore: ConfigStore
    private lateinit var pdfConverter: PdfConverter
    private lateinit var transport: TelegramTransport

    private var selectedUri: Uri? = null
    private var selectedFileName: String = ""
    private var selectedMimeType: String? = null

    private lateinit var fileInfoText: TextView
    private lateinit var copiesInput: EditText
    private lateinit var updateBannerText: TextView
    private lateinit var statusText: TextView

    private val pickFileLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            bindSourceUri(uri, contentResolver.getType(uri))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configStore = ConfigStore(this)
        if (!configStore.isConfigured()) {
            startActivity(Intent(this, SetupWizardActivity::class.java))
            finish()
            return
        }

        pdfConverter = PdfConverter(this)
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
            text = "PrintBridge"
            textSize = 24f
        }
        layout.addView(title)

        updateBannerText = TextView(this).apply {
            setPadding(0, 12, 0, 12)
            text = ""
        }
        layout.addView(updateBannerText)

        val btnPickFile = Button(this).apply { text = "Select File (PDF / Image)" }
        layout.addView(btnPickFile)

        fileInfoText = TextView(this).apply {
            setPadding(0, 16, 0, 16)
            text = "No file selected yet."
        }
        layout.addView(fileInfoText)

        copiesInput = EditText(this).apply {
            hint = "Copies (1 - 99)"
            setText("1")
        }
        layout.addView(copiesInput)

        val btnPrint = Button(this).apply { text = "Convert to PDF & Print" }
        val btnSetup = Button(this).apply { text = "Setup / QR / Settings" }
        layout.addView(btnPrint)
        layout.addView(btnSetup)

        statusText = TextView(this).apply {
            setPadding(0, 20, 0, 0)
            text = "Ready."
        }
        layout.addView(statusText)

        btnPickFile.setOnClickListener {
            pickFileLauncher.launch("*/*")
        }

        btnSetup.setOnClickListener {
            startActivity(Intent(this, SetupWizardActivity::class.java))
        }

        btnPrint.setOnClickListener {
            submitPrintJob()
        }

        handleIncomingShareIntent(intent)
        checkForAppUpdate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(incoming: Intent?) {
        if (incoming?.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val sharedUri = incoming.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (sharedUri != null) {
                bindSourceUri(sharedUri, incoming.type ?: contentResolver.getType(sharedUri))
            }
        }
    }

    private fun bindSourceUri(uri: Uri, mime: String?) {
        selectedUri = uri
        selectedMimeType = mime
        selectedFileName = resolveDisplayName(uri) ?: "document"
        fileInfoText.text = "File: $selectedFileName\nType: ${selectedMimeType ?: "unknown"}"
        statusText.text = "File ready to send."
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
        } ?: uri.lastPathSegment
    }

    private fun submitPrintJob() {
        val uri = selectedUri
        if (uri == null) {
            statusText.text = "Please select or share a file first."
            return
        }

        val config = configStore.load()
        if (config == null) {
            statusText.text = "Configuration missing. Opening Setup Wizard..."
            startActivity(Intent(this, SetupWizardActivity::class.java))
            return
        }

        val copies = copiesInput.text.toString().trim().toIntOrNull() ?: 1
        if (copies !in 1..99) {
            statusText.text = "Copies must be between 1 and 99."
            return
        }

        val job = PrintJob(
            sourceUri = uri,
            fileName = selectedFileName,
            mimeType = selectedMimeType,
            copies = copies
        )

        statusText.text = "Converting to printable PDF..."
        lifecycleScope.launch {
            val pdfResult = pdfConverter.toPrintablePdf(job)
            pdfResult.fold(
                onSuccess = { pdfFile ->
                    statusText.text = "Sending PDF (${copies}x) via Telegram..."
                    val sendResult = transport.sendPdfJob(
                        config = config,
                        pdfFile = pdfFile,
                        copies = copies,
                        originalFileName = job.fileName
                    )
                    sendResult.fold(
                        onSuccess = {
                            statusText.text = "Sent successfully! Waiting for Windows worker to print."
                        },
                        onFailure = { err ->
                            statusText.text = "Send failed: ${err.message}"
                        }
                    )
                },
                onFailure = { err ->
                    statusText.text = "PDF conversion failed: ${err.message}"
                }
            )
        }
    }

    private fun checkForAppUpdate() {
        // ضع رابط version.json الخاص بمستودعك على GitHub هنا عند تجهيزه
        val manifestUrl = "https://raw.githubusercontent.com/Sabouray/PrintBridge/main/version.json"
        val currentVersionCode = 1
        lifecycleScope.launch {
            when (val result = UpdateChecker(manifestUrl).check(currentVersionCode)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    updateBannerText.text =
                        "Update available: ${result.info.latestVersionName} -> ${result.info.downloadUrl}"
                }
                else -> Unit
            }
        }
    }
}
