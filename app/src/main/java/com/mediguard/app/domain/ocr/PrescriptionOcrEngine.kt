package com.mediguard.app.domain.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

object PrescriptionOcrEngine {

    const val MAX_PDF_PAGES = 10
    const val MAX_PDF_FILE_SIZE_BYTES = 15L * 1024L * 1024L // 15 MB

    sealed class OcrResult {
        data class Success(val text: String, val pageCount: Int = 1) : OcrResult()
        data class Empty(val message: String = "No text could be detected in this document. Please verify the lighting and image quality.") : OcrResult()
        data class Error(val message: String, val throwable: Throwable? = null) : OcrResult()
    }

    suspend fun processDocument(
        context: Context,
        uri: Uri,
        mimeType: String
    ): OcrResult = withContext(Dispatchers.IO) {
        try {
            val isPdf = mimeType.equals("application/pdf", ignoreCase = true) ||
                    uri.toString().endsWith(".pdf", ignoreCase = true)

            if (isPdf) {
                processPdf(context, uri)
            } else {
                processImage(context, uri)
            }
        } catch (e: Exception) {
            OcrResult.Error(e.message ?: "Failed to process document", e)
        }
    }

    suspend fun processImage(
        context: Context,
        uri: Uri
    ): OcrResult = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val inputImage = InputImage.fromFilePath(context, uri)
            val visionText = recognizeText(recognizer, inputImage)
            val fullText = formatVisionText(visionText)

            if (fullText.isBlank()) {
                OcrResult.Empty()
            } else {
                OcrResult.Success(fullText, pageCount = 1)
            }
        } catch (e: Exception) {
            OcrResult.Error("Error scanning image: ${e.message}", e)
        } finally {
            recognizer.close()
        }
    }

    suspend fun processBitmap(
        bitmap: Bitmap
    ): OcrResult = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val visionText = recognizeText(recognizer, inputImage)
            val fullText = formatVisionText(visionText)

            if (fullText.isBlank()) {
                OcrResult.Empty()
            } else {
                OcrResult.Success(fullText, pageCount = 1)
            }
        } catch (e: Exception) {
            OcrResult.Error("Error scanning photo: ${e.message}", e)
        } finally {
            recognizer.close()
        }
    }

    suspend fun processPdf(
        context: Context,
        uri: Uri,
        maxPages: Int = MAX_PDF_PAGES,
        maxFileSizeBytes: Long = MAX_PDF_FILE_SIZE_BYTES
    ): OcrResult = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        try {
            pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return@withContext OcrResult.Error("Could not open PDF file descriptor")

            val fileSize = pfd.statSize
            if (fileSize > maxFileSizeBytes) {
                return@withContext OcrResult.Error("PDF file size exceeds maximum limit of 15MB")
            }

            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages == 0) {
                return@withContext OcrResult.Empty("PDF document contains no pages")
            }

            val pagesToProcess = min(totalPages, maxPages)
            val combinedBuilder = StringBuilder()

            for (pageIndex in 0 until pagesToProcess) {
                val page = renderer.openPage(pageIndex)
                try {
                    // Calculate reasonable high-res dimensions (capped at 2048px width)
                    val baseWidth = page.width
                    val baseHeight = page.height
                    val scale = if (baseWidth > 0 && baseWidth < 1000) 2f else 1.5f
                    val targetWidth = (baseWidth * scale).toInt().coerceAtMost(2048)
                    val targetHeight = (baseHeight * scale).toInt().coerceAtMost(2048)

                    val pageBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    pageBitmap.eraseColor(Color.WHITE)

                    page.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val pageImage = InputImage.fromBitmap(pageBitmap, 0)
                    val pageVisionText = recognizeText(recognizer, pageImage)
                    val pageText = formatVisionText(pageVisionText)

                    if (pageText.isNotBlank()) {
                        if (totalPages > 1) {
                            combinedBuilder.append("--- Page ${pageIndex + 1} ---\n")
                        }
                        combinedBuilder.append(pageText).append("\n\n")
                    }

                    pageBitmap.recycle()
                } finally {
                    page.close()
                }
            }

            val resultText = combinedBuilder.toString().trim()
            if (resultText.isBlank()) {
                OcrResult.Empty("No readable text found in PDF document")
            } else {
                OcrResult.Success(resultText, pageCount = pagesToProcess)
            }
        } catch (e: Exception) {
            OcrResult.Error("Failed to parse PDF: ${e.message}", e)
        } finally {
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            recognizer.close()
        }
    }

    private suspend fun recognizeText(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage
    ): Text = suspendCancellableCoroutine { continuation ->
        recognizer.process(image)
            .addOnSuccessListener { text ->
                continuation.resume(text)
            }
            .addOnFailureListener { exception ->
                continuation.resumeWithException(exception)
            }
    }

    private fun formatVisionText(visionText: Text): String {
        val sb = StringBuilder()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                sb.append(line.text.trim()).append("\n")
            }
        }
        return sb.toString().trim()
    }
}
