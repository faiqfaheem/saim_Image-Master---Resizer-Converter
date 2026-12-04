package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Pro horizon & alignment grid overlay for Rotate / Straighten Studio.
 * Supports 3×3 Thirds, Fine 6×6 Horizon Level, and Center Crosshair modes,
 * with a subtle emerald-green level glow when aligned at exact 0°/90°/180°/270°.
 */
class StraightenGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class GridMode { OFF, THIRDS, FINE_LEVEL, CROSSHAIR }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var gridMode: GridMode = GridMode.THIRDS
    private var isLevel: Boolean = true

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }

    private val fineLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x2EFFFFFF
        strokeWidth = dp(0.8f)
        style = Paint.Style.STROKE
    }

    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC38BDF8.toInt()
        strokeWidth = dp(1.8f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDD10B981.toInt()
        strokeWidth = dp(2f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun setGridMode(mode: GridMode) {
        gridMode = mode
        visibility = if (mode == GridMode.OFF) GONE else VISIBLE
        invalidate()
    }

    fun getGridMode(): GridMode = gridMode

    fun cycleGridMode(): GridMode {
        val all = GridMode.entries
        val next = all[(gridMode.ordinal + 1) % all.size]
        setGridMode(next)
        return next
    }

    fun setLevelAligned(level: Boolean) {
        if (isLevel != level) {
            isLevel = level
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (gridMode == GridMode.OFF) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val accent = if (isLevel) levelPaint else centerPaint

        when (gridMode) {
            GridMode.THIRDS -> {
                for (i in 1..2) {
                    canvas.drawLine(w * i / 3f, 0f, w * i / 3f, h, linePaint)
                    canvas.drawLine(0f, h * i / 3f, w, h * i / 3f, linePaint)
                }
                val arm = dp(18f)
                canvas.drawLine(cx - arm, cy, cx + arm, cy, accent)
                canvas.drawLine(cx, cy - arm, cx, cy + arm, accent)
            }
            GridMode.FINE_LEVEL -> {
                for (i in 1..5) {
                    val p = if (i == 3) linePaint else fineLinePaint
                    canvas.drawLine(w * i / 6f, 0f, w * i / 6f, h, p)
                    canvas.drawLine(0f, h * i / 6f, w, h * i / 6f, p)
                }
                // Full horizon guide across center
                canvas.drawLine(dp(20f), cy, w - dp(20f), cy, accent)
                val tick = dp(10f)
                canvas.drawLine(cx, cy - tick, cx, cy + tick, accent)
            }
            GridMode.CROSSHAIR -> {
                canvas.drawLine(0f, cy, w, cy, accent)
                canvas.drawLine(cx, 0f, cx, h, linePaint)
                val r = dp(14f)
                canvas.drawCircle(cx, cy, r, accent)
            }
            GridMode.OFF -> Unit
        }
    }
}
