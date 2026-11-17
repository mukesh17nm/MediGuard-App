package com.mediguard.app.domain.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

/**
 * Safety-First OCR Engine for MediGuard.
 *
 * Execution Policy:
 * 1. Google ML Kit On-Device Text Recognition is the PRIMARY and OFFLINE OCR engine.
 * 2. Cloud Vision (Gemini) is NEVER invoked automatically or without explicit user consent.
 * 3. EXIF orientation correction is performed before OCR to ensure right-side-up reading.
 * 4. Image dimensions and file size are strictly validated before processing.
 * 5. Grayscale & contrast enhancement is applied locally if ink contrast is low.
 * 6. OCR confidence represents character recognition quality, NEVER clinical correctness.
 */
object PrescriptionOcrEngine {

    const val MAX_IMAGE_FILE_SIZE_BYTES = 20L * 1024L * 1024L // 20 MB
    const val MIN_IMAGE_DIMENSION_PX = 100
    const val MAX_IMAGE_DIMENSION_PX = 4096
    const val MAX_PDF_PAGES = 10
    const val MAX_PDF_FILE_SIZE_BYTES = 15L * 1024L * 1024L // 15 MB

    sealed class OcrResult {
        data class Success(val text: String, val pageCount: Int = 1) : OcrResult()
        data class Empty(val message: String = "No readable text detected in this document. Please ensure good lighting and clear focus.") : OcrResult()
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

    /**
     * Primary on-device image OCR with EXIF orientation correction and dimension validation.
     */
    suspend fun processImage(
        context: Context,
        uri: Uri
    ): OcrResult = withContext(Dispatchers.IO) {
        val bitmapResult = decodeBitmapWithOrientationAndValidation(context, uri)
        if (bitmapResult.isFailure) {
            val ex = bitmapResult.exceptionOrNull()
            return@withContext OcrResult.Error(ex?.message ?: "Invalid image file", ex)
        }

        val bitmap = bitmapResult.getOrThrow()
        try {
            processBitmapInternal(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Primary on-device bitmap OCR (e.g., from direct camera capture preview).
     */
    suspend fun processBitmap(
        bitmap: Bitmap
    ): OcrResult = withContext(Dispatchers.IO) {
        if (bitmap.width < MIN_IMAGE_DIMENSION_PX || bitmap.height < MIN_IMAGE_DIMENSION_PX) {
            return@withContext OcrResult.Error(
                "Image dimensions too small (${bitmap.width}x${bitmap.height}px). Minimum required is ${MIN_IMAGE_DIMENSION_PX}x${MIN_IMAGE_DIMENSION_PX}px."
            )
        }
        processBitmapInternal(bitmap)
    }

    /**
     * Processes bitmap strictly on-device using ML Kit Text Recognition.
     * Applies contrast enhancement as a second pass if text length is sparse (< 30 chars).
     */
    private suspend fun processBitmapInternal(bitmap: Bitmap): OcrResult {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val visionText = recognizeText(recognizer, inputImage)
            var fullText = formatVisionText(visionText)

            // If initial pass detected very little text, try on-device contrast enhancement
            if (fullText.length < 30) {
                val enhancedBitmap = enhanceBitmapContrast(bitmap)
                if (enhancedBitmap != null) {
                    try {
                        val enhancedImage = InputImage.fromBitmap(enhancedBitmap, 0)
                        val enhancedVision = recognizeText(recognizer, enhancedImage)
                        val enhancedText = formatVisionText(enhancedVision)
                        if (enhancedText.length > fullText.length) {
                            fullText = enhancedText
                        }
                    } finally {
                        enhancedBitmap.recycle()
                    }
                }
            }

            if (fullText.isBlank()) {
                OcrResult.Empty()
            } else {
                OcrResult.Success(fullText, pageCount = 1)
            }
        } catch (e: Exception) {
            OcrResult.Error("On-device OCR error: ${e.message}", e)
        } finally {
            recognizer.close()
        }
    }

    /**
     * Optional Cloud OCR Fallback using Gemini Vision.
     * STRICT REQUIREMENT: Only invoked if userConsentGranted == true.
     */
    suspend fun processWithCloudVision(
        context: Context?,
        uri: Uri?,
        userConsentGranted: Boolean
    ): OcrResult = withContext(Dispatchers.IO) {
        if (!userConsentGranted) {
            return@withContext OcrResult.Error("Cloud OCR cancelled: explicit user consent is required before transmitting prescription images.")
        }

        if (context == null || uri == null) {
            return@withContext OcrResult.Error("Context or Image URI is missing.")
        }

        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            return@withContext OcrResult.Error("Failed to read image for cloud transcription: ${e.message}", e)
        }

        if (bytes == null || bytes.isEmpty()) {
            return@withContext OcrResult.Error("Prescription image is empty (0 bytes).")
        }

        if (bytes.size > MAX_IMAGE_FILE_SIZE_BYTES) {
            return@withContext OcrResult.Error("Image exceeds 20MB limit for cloud analysis.")
        }

        val cloudText = queryGeminiVisionWithBytes(bytes)
        if (!cloudText.isNullOrBlank()) {
            OcrResult.Success(cloudText, pageCount = 1)
        } else {
            OcrResult.Empty("Cloud AI Vision could not extract readable text from this prescription.")
        }
    }

    /**
     * Validates image file size, dimensions, format, and applies EXIF orientation correction.
     */
    private fun decodeBitmapWithOrientationAndValidation(context: Context, uri: Uri): Result<Bitmap> {
        // 1. File size validation
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val fileSize = pfd.statSize
                if (fileSize > MAX_IMAGE_FILE_SIZE_BYTES) {
                    return Result.failure(IllegalArgumentException("Image file size (${fileSize / (1024 * 1024)}MB) exceeds maximum limit of 20MB."))
                }
                if (fileSize <= 0) {
                    return Result.failure(IllegalArgumentException("Selected image file is empty (0 bytes)."))
                }
            }
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Unable to inspect image file: ${e.message}", e))
        }

        // 2. Decode bounds to validate dimensions without allocating full memory
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Unable to decode image bounds: ${e.message}", e))
        }

        val origWidth = boundsOptions.outWidth
        val origHeight = boundsOptions.outHeight
        if (origWidth < MIN_IMAGE_DIMENSION_PX || origHeight < MIN_IMAGE_DIMENSION_PX) {
            return Result.failure(
                IllegalArgumentException("Image dimensions too small (${origWidth}x${origHeight}px). Minimum required is ${MIN_IMAGE_DIMENSION_PX}x${MIN_IMAGE_DIMENSION_PX}px.")
            )
        }

        // Check format
        val mimeType = boundsOptions.outMimeType
        if (mimeType != null && !mimeType.startsWith("image/")) {
            return Result.failure(IllegalArgumentException("Unsupported file type: $mimeType. Please provide a JPEG, PNG, or WEBP image."))
        }

        // 3. Downsample if extremely huge (> 4096px) to avoid OutOfMemoryError
        var sampleSize = 1
        var w = origWidth
        var h = origHeight
        while (w > MAX_IMAGE_DIMENSION_PX || h > MAX_IMAGE_DIMENSION_PX) {
            sampleSize *= 2
            w /= 2
            h /= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decodedBitmap = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }
        } catch (e: Exception) {
            null
        } ?: return Result.failure(IllegalStateException("Failed to decode image data into bitmap."))

        // 4. EXIF Orientation inspection & correction
        val rotationDegrees = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }

        val finalBitmap = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(decodedBitmap, 0, 0, decodedBitmap.width, decodedBitmap.height, matrix, true)
            if (rotated != decodedBitmap) {
                decodedBitmap.recycle()
            }
            rotated
        } else {
            decodedBitmap
        }

        return Result.success(finalBitmap)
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
                    val baseWidth = page.width
                    val baseHeight = page.height
                    val scale = if (baseWidth in 1..999) 2f else 1.5f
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

    /**
     * Preserves OCR text blocks and lines in vertical top-to-bottom reading order.
     */
    private fun formatVisionText(visionText: Text): String {
        val sb = StringBuilder()
        val sortedBlocks = visionText.textBlocks.sortedBy { it.boundingBox?.top ?: 0 }
        for (block in sortedBlocks) {
            val sortedLines = block.lines.sortedBy { it.boundingBox?.top ?: 0 }
            for (line in sortedLines) {
                val t = line.text.trim()
                if (t.isNotEmpty()) {
                    sb.append(t).append("\n")
                }
            }
        }
        return sb.toString().trim()
    }

    private fun enhanceBitmapContrast(original: Bitmap): Bitmap? {
        return try {
            val width = original.width
            val height = original.height
            val enhanced = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(enhanced)
            val paint = Paint()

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
            enhanced
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryGeminiVisionWithBytes(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        try {
            val apiKey = com.mediguard.app.BuildConfig.GEMINI_API_KEY.trim().removeSurrounding("\"")
            if (apiKey.isBlank() || apiKey == "placeholder") return@withContext null
            if (bytes.isEmpty() || bytes.size > MAX_IMAGE_FILE_SIZE_BYTES) return@withContext null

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
                    You are an expert clinical document transcription AI specializing in doctor prescriptions.
                    Transcribe every handwritten and printed element of this medical document accurately.
                    
                    CRITICAL PRESCRIPTION RULES:
                    1. Transcribe EVERY SINGLE medication visible.
                    2. For each medication, format on its own line:
                       - Drug form (Tab. / Cap. / Syp. / Inj. / Oint.)
                       - Medicine name (accurately deciphered)
                       - Strength (e.g., 500mg, 40mg)
                       - Frequency schedule (e.g., 1-0-1, OD, BD, TDS)
                       - Food timing (e.g., after meals, before meals)
                       - Duration (e.g., x 5 days, x 1 week)
                    
                    Output plain clean text without markdown formatting or conversational preamble.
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
