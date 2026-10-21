package com.mediguard.app.domain.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
import java.net.HttpURLConnection
import java.net.URL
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
        // 1. High-fidelity Gemini Multimodal Vision (reads cursive handwriting, all medicines, and lab reports)
        val visionResult = queryGeminiVisionFallback(context, uri)
        if (!visionResult.isNullOrBlank()) {
            return@withContext OcrResult.Success(visionResult, pageCount = 1)
        }

        // 2. On-device ML Kit fallback (offline support)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val inputImage = InputImage.fromFilePath(context, uri)
            val visionText = recognizeText(recognizer, inputImage)
            var fullText = formatVisionText(visionText)

            // If initial pass detected very little text, try contrast enhancement
            if (fullText.length < 30) {
                val enhancedBitmap = enhanceBitmapForOcr(context, uri)
                if (enhancedBitmap != null) {
                    val enhancedImage = InputImage.fromBitmap(enhancedBitmap, 0)
                    val enhancedVision = recognizeText(recognizer, enhancedImage)
                    val enhancedText = formatVisionText(enhancedVision)
                    enhancedBitmap.recycle()
                    if (enhancedText.length > fullText.length) {
                        fullText = enhancedText
                    }
                }
            }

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
        // 1. High-fidelity Gemini Multimodal Vision first
        try {
            val bos = java.io.ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bos)
            val bytes = bos.toByteArray()
            val visionResult = queryGeminiVisionWithBytes(bytes)
            if (!visionResult.isNullOrBlank()) {
                return@withContext OcrResult.Success(visionResult, pageCount = 1)
            }
        } catch (_: Exception) {}

        // 2. On-device ML Kit fallback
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

    private fun enhanceBitmapForOcr(context: Context, uri: Uri): Bitmap? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val original = BitmapFactory.decodeStream(input) ?: return null
            input.close()

            val width = original.width
            val height = original.height
            val enhanced = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(enhanced)
            val paint = Paint()

            // High contrast grayscale ColorMatrix to sharpen faint ink on paper
            val matrix = ColorMatrix()
            matrix.setSaturation(0f)
            val contrast = 1.35f
            val translate = (-0.5f * contrast + 0.5f) * 255f
            val contrastMatrix = ColorMatrix(floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            ))
            matrix.postConcat(contrastMatrix)
            paint.colorFilter = ColorMatrixColorFilter(matrix)
            canvas.drawBitmap(original, 0f, 0f, paint)
            original.recycle()
            enhanced
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryGeminiVisionFallback(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
            queryGeminiVisionWithBytes(bytes)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryGeminiVisionWithBytes(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        try {
            val apiKey = com.mediguard.app.BuildConfig.GEMINI_API_KEY.trim().removeSurrounding("\"")
            if (apiKey.isBlank() || apiKey == "placeholder") return@withContext null
            if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return@withContext null

            val base64Data = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            val models = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite")

            for (model in models) {
                try {
                    val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        connectTimeout = 12000
                        readTimeout = 18000
                        doOutput = true
                    }

                    val prompt = """
                    You are an expert clinical document transcription AI specializing in Indian doctor prescriptions and medical laboratory reports.
                    Carefully examine and transcribe every handwritten and printed element of this medical document.
                    
                    CRITICAL PRESCRIPTION RULES:
                    1. Transcribe EVERY SINGLE medication visible on the prescription. Do NOT miss or omit any tablet, capsule, syrup, drop, injection, gum paint, or ointment.
                    2. For each medication, format clearly on its own line:
                       - Drug prefix (Tab. / Cap. / Syp. / Adv: / Inj.)
                       - Medicine name accurately deciphered (e.g., Augmentin 625, Enzoflam, Pan-D, Hexigel)
                       - Strength / concentration (e.g., 625mg, 40mg, 1%)
                       - Frequency schedule (e.g., 1-0-1, 1-0-0, 1-1-1, BD, OD, TDS)
                       - Food timing (e.g., after meals, before meals, with food)
                       - Duration (e.g., x 5 days, x 1 week, x 1 month)
                       - Special administration instructions (e.g., gum paint massage, apply locally, with warm water)
                    
                    CRITICAL LAB REPORT RULES (Blood tests, Sugar, BP, Lipid, Urine, Eye):
                    1. Transcribe patient name, age, gender, date, and referring doctor.
                    2. For all test parameters (Fasting/PPBS Glucose, HbA1c, Blood Pressure, Hemoglobin, Lipid Profile, Urine Pus cells, Eye refraction):
                       - Parameter Name
                       - Observed Value
                       - Units (e.g., mg/dL, mmHg, g/dL, %)
                       - Reference Interval / Biological Reference Range
                    
                    Output plain clean text without markdown code blocks, backticks, or conversational preamble.
                    """.trimIndent()

                    val escapedPrompt = org.json.JSONObject.quote(prompt)
                    val payload = """
                    {
                      "contents": [{
                        "parts": [
                          {"text": $escapedPrompt},
                          {
                            "inline_data": {
                              "mime_type": "image/jpeg",
                              "data": "$base64Data"
                            }
                          }
                        ]
                      }],
                      "generationConfig": {
                        "temperature": 0.1,
                        "maxOutputTokens": 2048
                      }
                    }
                    """.trimIndent()

                    conn.outputStream.use { os ->
                        os.write(payload.toByteArray(Charsets.UTF_8))
                    }

                    if (conn.responseCode in 200..299) {
                        val responseBody = conn.inputStream.bufferedReader().use { it.readText() }
                        val text = parseGeminiResponseText(responseBody)
                        if (!text.isNullOrBlank()) {
                            return@withContext text.trim()
                        }
                    }
                } catch (_: Exception) {
                    // Try next model if one fails
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseGeminiResponseText(json: String): String? {
        val pattern = Regex(""""text"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        val match = pattern.find(json) ?: return null
        val raw = match.groupValues[1]
        return raw.replace("\\n", "\n")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\r", "")
            .replace("\\t", "\t")
    }
}
