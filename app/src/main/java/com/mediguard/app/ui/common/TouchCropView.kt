package com.mediguard.app.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

class TouchCropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var isCircular: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private var sourceBitmap: Bitmap? = null
    private val drawMatrix = Matrix()
    private val matrixValues = FloatArray(9)

    private val cropWindow = RectF()
    private val scrimPaint = Paint().apply {
        color = Color.parseColor("#B3000000") // 70% black scrim
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00897B")
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val scaleFactor = detector.scaleFactor
            drawMatrix.postScale(scaleFactor, scaleFactor, detector.focusX, detector.focusY)
            clampMatrix()
            invalidate()
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            drawMatrix.postTranslate(-distanceX, -distanceY)
            clampMatrix()
            invalidate()
            return true
        }
    })

    fun setImageBitmap(bitmap: Bitmap) {
        this.sourceBitmap = bitmap
        initMatrix()
        invalidate()
    }

    fun rotate90() {
        if (sourceBitmap == null) return
        val centerX = cropWindow.centerX()
        val centerY = cropWindow.centerY()
        drawMatrix.postRotate(90f, centerX, centerY)
        clampMatrix()
        invalidate()
    }

    fun zoomIn() {
        val centerX = cropWindow.centerX()
        val centerY = cropWindow.centerY()
        drawMatrix.postScale(1.25f, 1.25f, centerX, centerY)
        clampMatrix()
        invalidate()
    }

    fun zoomOut() {
        val centerX = cropWindow.centerX()
        val centerY = cropWindow.centerY()
        drawMatrix.postScale(0.8f, 0.8f, centerX, centerY)
        clampMatrix()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val padding = 24f * resources.displayMetrics.density
        val size = min(w - padding * 2, h - padding * 2)
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        cropWindow.set(left, top, left + size, top + size)
        initMatrix()
    }

    private fun initMatrix() {
        val bmp = sourceBitmap ?: return
        if (cropWindow.width() <= 0 || cropWindow.height() <= 0) return

        drawMatrix.reset()
        val scaleX = cropWindow.width() / bmp.width.toFloat()
        val scaleY = cropWindow.height() / bmp.height.toFloat()
        val initialScale = max(scaleX, scaleY)

        drawMatrix.postScale(initialScale, initialScale)
        val scaledW = bmp.width * initialScale
        val scaledH = bmp.height * initialScale
        val dx = cropWindow.left + (cropWindow.width() - scaledW) / 2f
        val dy = cropWindow.top + (cropWindow.height() - scaledH) / 2f
        drawMatrix.postTranslate(dx, dy)
        clampMatrix()
    }

    private fun clampMatrix() {
        val bmp = sourceBitmap ?: return
        val rect = RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
        drawMatrix.mapRect(rect)

        var deltaX = 0f
        var deltaY = 0f

        if (rect.width() < cropWindow.width()) {
            val s = cropWindow.width() / rect.width()
            drawMatrix.postScale(s, s, cropWindow.centerX(), cropWindow.centerY())
            return clampMatrix()
        }
        if (rect.height() < cropWindow.height()) {
            val s = cropWindow.height() / rect.height()
            drawMatrix.postScale(s, s, cropWindow.centerX(), cropWindow.centerY())
            return clampMatrix()
        }

        if (rect.left > cropWindow.left) {
            deltaX = cropWindow.left - rect.left
        } else if (rect.right < cropWindow.right) {
            deltaX = cropWindow.right - rect.right
        }

        if (rect.top > cropWindow.top) {
            deltaY = cropWindow.top - rect.top
        } else if (rect.bottom < cropWindow.bottom) {
            deltaY = cropWindow.bottom - rect.bottom
        }

        drawMatrix.postTranslate(deltaX, deltaY)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scaleDetector.onTouchEvent(event)
        handled = gestureDetector.onTouchEvent(event) || handled
        return handled || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = sourceBitmap ?: return

        // 1. Draw transformed image
        canvas.drawBitmap(bmp, drawMatrix, null)

        // 2. Draw scrim mask over the view with cutout
        val layerId = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        if (isCircular) {
            val radius = cropWindow.width() / 2f
            canvas.drawCircle(cropWindow.centerX(), cropWindow.centerY(), radius, clearPaint)
            canvas.restoreToCount(layerId)
            canvas.drawCircle(cropWindow.centerX(), cropWindow.centerY(), radius, borderPaint)
        } else {
            val cornerRadius = 16f * resources.displayMetrics.density
            canvas.drawRoundRect(cropWindow, cornerRadius, cornerRadius, clearPaint)
            canvas.restoreToCount(layerId)
            canvas.drawRoundRect(cropWindow, cornerRadius, cornerRadius, borderPaint)
        }
    }

    fun cropImage(): Bitmap? {
        val bmp = sourceBitmap ?: return null
        val targetSize = 512 // 512x512 high quality crop output
        val cropped = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(cropped)

        val invertMatrix = Matrix()
        if (!drawMatrix.invert(invertMatrix)) return null

        val mappedCropWindow = RectF()
        invertMatrix.mapRect(mappedCropWindow, cropWindow)

        val srcLeft = mappedCropWindow.left.coerceAtLeast(0f)
        val srcTop = mappedCropWindow.top.coerceAtLeast(0f)
        val srcWidth = mappedCropWindow.width().coerceAtMost(bmp.width - srcLeft)
        val srcHeight = mappedCropWindow.height().coerceAtMost(bmp.height - srcTop)

        if (srcWidth <= 0 || srcHeight <= 0) return null

        val scale = targetSize / cropWindow.width()
        val cropMatrix = Matrix(drawMatrix).apply {
            postTranslate(-cropWindow.left, -cropWindow.top)
            postScale(scale, scale)
        }

        canvas.drawBitmap(bmp, cropMatrix, Paint(Paint.FILTER_BITMAP_FLAG))

        if (isCircular) {
            val circularResult = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val circCanvas = Canvas(circularResult)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val radius = targetSize / 2f
            circCanvas.drawCircle(radius, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            circCanvas.drawBitmap(cropped, 0f, 0f, paint)
            cropped.recycle()
            return circularResult
        }

        return cropped
    }
}
