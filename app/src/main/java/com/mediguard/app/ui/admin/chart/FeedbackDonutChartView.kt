package com.mediguard.app.ui.admin.chart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.mediguard.app.domain.model.FeedbackCategoryStat
import kotlin.math.min

class FeedbackDonutChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var categoryStats: List<FeedbackCategoryStat> = emptyList()
    private var totalCount: Int = 0

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 32f
        strokeCap = Paint.Cap.ROUND
    }

    private val centerNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1F2937")
        textSize = 52f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val centerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6B7280")
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }

    private val oval = RectF()

    fun setData(stats: List<FeedbackCategoryStat>) {
        categoryStats = stats
        totalCount = stats.sumOf { it.count }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val size = min(width, height).toFloat()
        if (size <= 0f) return

        val stroke = 32f
        arcPaint.strokeWidth = stroke

        val padding = stroke / 2f + 16f
        oval.set(
            (width - size) / 2f + padding,
            (height - size) / 2f + padding,
            (width + size) / 2f - padding,
            (height + size) / 2f - padding
        )

        val cx = width / 2f
        val cy = height / 2f

        if (categoryStats.isEmpty() || totalCount == 0) {
            arcPaint.color = Color.parseColor("#E5E7EB")
            canvas.drawArc(oval, 0f, 360f, false, arcPaint)
            canvas.drawText("0", cx, cy + 12f, centerNumberPaint)
            canvas.drawText("Total", cx, cy + 42f, centerLabelPaint)
            return
        }

        var startAngle = -90f
        val spacing = 3f // Subtle gap between slices

        for (item in categoryStats) {
            if (item.count <= 0) continue

            val sweep = (item.count.toFloat() / totalCount.toFloat()) * 360f
            val actualSweep = (sweep - spacing).coerceAtLeast(1f)

            try {
                arcPaint.color = Color.parseColor(item.colorHex)
            } catch (_: Exception) {
                arcPaint.color = Color.parseColor("#00897B")
            }

            canvas.drawArc(oval, startAngle, actualSweep, false, arcPaint)
            startAngle += sweep
        }

        // Draw center text
        canvas.drawText(totalCount.toString(), cx, cy + 8f, centerNumberPaint)
        canvas.drawText("Total", cx, cy + 40f, centerLabelPaint)
    }
}
