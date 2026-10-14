package com.mediguard.app.ui.admin.chart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.mediguard.app.domain.model.ChartPoint

class UserGrowthChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var dataPoints: List<ChartPoint> = emptyList()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#00897B")
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#00897B")
    }

    private val pointInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#E5E7EB")
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CA3AF")
        textSize = 28f
        textAlign = Paint.Align.RIGHT
    }

    private val xTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CA3AF")
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }

    private val touchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#004D40")
        pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    }

    private val linePath = Path()
    private val fillPath = Path()

    private var selectedIndex: Int = -1

    fun setData(points: List<ChartPoint>) {
        dataPoints = points
        selectedIndex = -1
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val paddingLeft = 70f
        val paddingRight = 40f
        val paddingTop = 40f
        val paddingBottom = 60f

        val graphWidth = width - paddingLeft - paddingRight
        val graphHeight = height - paddingTop - paddingBottom

        if (graphWidth <= 0 || graphHeight <= 0) return

        // 1. Draw horizontal grid lines and Y-axis labels
        val yLabels = listOf("400", "300", "200", "100", "0")
        val gridStep = graphHeight / (yLabels.size - 1)

        for (i in yLabels.indices) {
            val y = paddingTop + i * gridStep
            canvas.drawLine(paddingLeft, y, width - paddingRight, y, gridPaint)
            canvas.drawText(yLabels[i], paddingLeft - 16f, y + 10f, textPaint)
        }

        if (dataPoints.isEmpty()) {
            return
        }

        val maxValue = (dataPoints.maxOfOrNull { it.value } ?: 400f).coerceAtLeast(400f)
        val minValue = 0f

        val xStep = if (dataPoints.size > 1) graphWidth / (dataPoints.size - 1) else graphWidth

        val coordinates = mutableListOf<Pair<Float, Float>>()
        for (i in dataPoints.indices) {
            val x = paddingLeft + i * xStep
            val normalizedVal = (dataPoints[i].value - minValue) / (maxValue - minValue)
            val y = paddingTop + graphHeight - (normalizedVal * graphHeight)
            coordinates.add(Pair(x, y.coerceIn(paddingTop, paddingTop + graphHeight)))
        }

        // 2. Draw smooth cubic Bezier curve
        linePath.reset()
        fillPath.reset()

        linePath.moveTo(coordinates[0].first, coordinates[0].second)
        fillPath.moveTo(coordinates[0].first, paddingTop + graphHeight)
        fillPath.lineTo(coordinates[0].first, coordinates[0].second)

        for (i in 0 until coordinates.size - 1) {
            val p0 = coordinates[i]
            val p1 = coordinates[i + 1]

            val cx = (p0.first + p1.first) / 2f
            linePath.cubicTo(cx, p0.second, cx, p1.second, p1.first, p1.second)
            fillPath.cubicTo(cx, p0.second, cx, p1.second, p1.first, p1.second)
        }

        fillPath.lineTo(coordinates.last().first, paddingTop + graphHeight)
        fillPath.close()

        // Gradient shader for fill
        val gradient = LinearGradient(
            0f, paddingTop, 0f, paddingTop + graphHeight,
            Color.parseColor("#4D00897B"),
            Color.parseColor("#0000897B"),
            Shader.TileMode.CLAMP
        )
        fillPaint.shader = gradient

        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(linePath, linePaint)

        // 3. Draw data dots and X-axis labels
        for (i in coordinates.indices) {
            val (x, y) = coordinates[i]
            canvas.drawCircle(x, y, 9f, pointPaint)
            canvas.drawCircle(x, y, 5f, pointInnerPaint)

            // Draw X label
            canvas.drawText(dataPoints[i].label, x, height - 12f, xTextPaint)
        }

        // 4. Draw touch scrub highlight if active
        if (selectedIndex in coordinates.indices) {
            val (sx, sy) = coordinates[selectedIndex]
            canvas.drawLine(sx, paddingTop, sx, paddingTop + graphHeight, touchPaint)
            canvas.drawCircle(sx, sy, 14f, pointPaint)
            canvas.drawCircle(sx, sy, 7f, pointInnerPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (dataPoints.isEmpty()) return super.onTouchEvent(event)

        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val paddingLeft = 70f
                val paddingRight = 40f
                val graphWidth = width - paddingLeft - paddingRight
                val xStep = if (dataPoints.size > 1) graphWidth / (dataPoints.size - 1) else graphWidth

                val touchX = event.x.coerceIn(paddingLeft, width - paddingRight)
                val index = (((touchX - paddingLeft) / xStep) + 0.5f).toInt().coerceIn(0, dataPoints.size - 1)

                if (index != selectedIndex) {
                    selectedIndex = index
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                selectedIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
