package com.printbridge.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import com.printbridge.app.core.model.PageOrientation
import com.printbridge.app.core.model.PrintJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

class PdfConverter(
    private val context: Context
) {
    // أبعاد صفحة A4 بالنقاط (1 inch = 72 pt -> 595 x 842 pt)
    private companion object {
        const val A4_SHORT_SIDE = 595
        const val A4_LONG_SIDE = 842
        const val MARGIN_PT = 28 // حوالي 0.39 بوصة وهوامش متزنة
    }

    suspend fun toPrintablePdf(job: PrintJob): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outDir = File(context.cacheDir, "printbridge_pdfs").apply { mkdirs() }
            val safeBaseName = job.fileName.substringBeforeLast(".").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val outFile = File(outDir, "${safeBaseName}_printable.pdf")

            val mime = job.mimeType.orEmpty().lowercase()
            val isPdf = mime == "application/pdf" || job.fileName.lowercase().endsWith(".pdf")
            val isImage = mime.startsWith("image/") ||
                job.fileName.lowercase().let {
                    it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp")
                }

            when {
                isPdf -> {
                    context.contentResolver.openInputStream(job.sourceUri)?.use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output)
                        }
                    } ?: error("Cannot open source PDF stream")
                }

                isImage -> {
                    val bitmap = decodeBitmapSafely(job) ?: error("Cannot decode source image")
                    try {
                        writeImageToPdf(bitmap, job.orientation, outFile)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }

                else -> {
                    error("Unsupported file type in MVP (${job.mimeType ?: "unknown"}). PDF and images are supported first.")
                }
            }

            require(outFile.exists() && outFile.length() > 0L) { "Generated PDF is empty" }
            outFile
        }
    }

    private fun decodeBitmapSafely(job: PrintJob): Bitmap? {
        // قراءة الأبعاد أولاً لتجنب استهلاك ذاكرة زائد للصور الضخمة
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(job.sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }

        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > 2400) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        return context.contentResolver.openInputStream(job.sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }

    private fun writeImageToPdf(bitmap: Bitmap, orientation: PageOrientation, outFile: File) {
        val useLandscape = when (orientation) {
            PageOrientation.LANDSCAPE -> true
            PageOrientation.PORTRAIT -> false
            PageOrientation.AUTO -> bitmap.width > bitmap.height
        }

        val pageWidth = if (useLandscape) A4_LONG_SIDE else A4_SHORT_SIDE
        val pageHeight = if (useLandscape) A4_SHORT_SIDE else A4_LONG_SIDE

        val printableLeft = MARGIN_PT
        val printableTop = MARGIN_PT
        val printableRight = pageWidth - MARGIN_PT
        val printableBottom = pageHeight - MARGIN_PT
        val printableWidth = printableRight - printableLeft
        val printableHeight = printableBottom - printableTop

        val scale = min(
            printableWidth.toFloat() / bitmap.width.toFloat(),
            printableHeight.toFloat() / bitmap.height.toFloat()
        )

        val drawWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val drawHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)

        // توسيط المحتوى داخل حدود الطباعة مع الحفاظ على الهوامش
        val left = printableLeft + ((printableWidth - drawWidth) / 2)
        val top = printableTop + ((printableHeight - drawHeight) / 2)
        val destRect = Rect(left, top, left + drawWidth, top + drawHeight)

        val document = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = document.startPage(pageInfo)
            val canvas: Canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(bitmap, null, destRect, paint)

            document.finishPage(page)
            FileOutputStream(outFile).use { fos ->
                document.writeTo(fos)
            }
        } finally {
            document.close()
        }
    }
}
