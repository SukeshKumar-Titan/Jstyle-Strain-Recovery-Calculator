package com.fastrack.reflex.strainrecoverydemo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Port of iOS CustomeChartView (ECG mode).
 *
 * - Grid: each second split into 5 cells (200 ms), thicker line every 5 cells.
 * - Sweep mode: once the screen is full, new points overwrite from [index]
 *   and a gap of [blankCount] points is left in front of the newest point.
 * - Vertical scale is recomputed from max/min of the visible points on every add.
 *
 * Sizes from the iOS code are in points; they are multiplied by the screen density here.
 */
class EcgChartView(
    context: Context,
    singleNumber: Int,
    maxSeconds: Int
) : View(context) {

    private val density = resources.displayMetrics.density

    var showTime: Float = maxSeconds.toFloat()
    var singleNumber: Int = singleNumber
    var maxCount: Int = maxSeconds * singleNumber
    var minValue = 0f
    var maxValue = 0f
    var dataBase = 0f
    var blankCount = 0

    private var allDatas = FloatArray(maxCount)
    private var count = 0
    private var index = 0

    private var chartWidth = 0f
    private var chartHeight = 0f

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb((0.2f * 255).toInt(), 1, 0x34, 0x49)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(228, 35, 42)
    }
    private val path = Path()

    init {
        setBackgroundColor(Color.TRANSPARENT)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        chartWidth = w.toFloat()
        chartHeight = h - 30f * density
    }

    private fun drawGrid(canvas: Canvas) {
        if (showTime <= 0f || chartWidth <= 0f || chartHeight <= 0f) return

        val width = chartWidth / showTime / 5f // 5 cells per second, 200 ms each
        val temp = (chartHeight / width).toInt() + 1
        val tempHeight = temp * width - chartHeight

        // Horizontal lines
        gridPaint.strokeWidth = 0.3f * density
        for (i in 0 until (chartHeight / width).toInt() + 1) {
            val y = chartHeight - i * width - tempHeight
            canvas.drawLine(0f, y, chartWidth, y, gridPaint)
        }
        // Vertical lines
        for (i in 0 until (chartWidth / width).toInt() + 1) {
            gridPaint.strokeWidth = (if (i % 5 == 0 && i != 0) 1f else 0.3f) * density
            canvas.drawLine(width * i, chartHeight, width * i, 0f, gridPaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Grid first, so it shows before any data arrives
        drawGrid(canvas)
        if (count == 0) return

        val range = maxValue - minValue
        if (range == 0f || !range.isFinite()) return

        val step = chartWidth / (showTime * singleNumber)
        path.reset()
        for (i in 0 until count) {
            val x = i * step
            val y = (dataBase - allDatas[i]) / range * chartHeight
            if (i == 0) {
                val idx = if (index == 0) count - 1 else index
                if (count <= idx) return
                path.moveTo(x, y)
            } else if (i != count - 1) {
                if (index != 0 && i >= index && i <= index + blankCount) {
                    if (i == index + blankCount - 1) path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            } else {
                canvas.drawPath(path, linePaint)
            }
        }
    }

    /** Same as iOS addShowDatasECG:. An empty list clears the chart. */
    fun addShowDatasECG(datas: List<Float>) {
        if (datas.isEmpty()) {
            index = 0
            count = 0
        }
        for (num in datas) {
            if (count < maxCount) {
                allDatas[count++] = num
            } else {
                allDatas[index] = num
                index++
                if (index >= maxCount) index = 0
            }
        }

        if (count > 0) {
            var max = allDatas[0]
            var min = allDatas[0]
            for (i in 1 until count) {
                val v = allDatas[i]
                if (v > max) max = v
                if (v < min) min = v
            }
            maxValue = max + (max - min) / 2
            minValue = min - (max - min) / 2
            dataBase = max + (max - min) / 2
        }
        invalidate()
    }

    fun addShowDataECG(value: Float) = addShowDatasECG(listOf(value))
}
