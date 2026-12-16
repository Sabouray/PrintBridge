package com.printbridge.app.core.model

import android.net.Uri

enum class PageOrientation {
    AUTO,
    PORTRAIT,
    LANDSCAPE
}

data class PrintJob(
    val sourceUri: Uri,
    val fileName: String,
    val mimeType: String?,
    val copies: Int = 1,
    val orientation: PageOrientation = PageOrientation.AUTO
) {
    init {
        require(copies in 1..99) { "Copies must be between 1 and 99" }
        require(fileName.isNotBlank()) { "File name cannot be blank" }
    }
}
