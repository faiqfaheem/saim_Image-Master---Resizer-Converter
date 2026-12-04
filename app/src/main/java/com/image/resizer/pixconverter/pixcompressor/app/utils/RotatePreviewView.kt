package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * WYSIWYG Rotate & Straighten preview canvas.
 * - Matches RotateViewModel's export matrix pixel-for-pixel (rotation + screen-space flips).
 * - Automatically fits rotated photo inside stage at ANY angle (no 90° top/bottom clipping).
 * - Visualizes Corner Fill modes live: Auto-Crop (with subtle outer bleed veil),
 *   Transparent (checkerboard), Pure White, and Pure Black.
 * - Supports press-and-hold Compare Original mode.
 */
class RotatePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class CornerMode { AUTO_CROP, TRANSPARENT, WHITE, BLACK }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var bitmap: Bitmap? = null

    // Target transform state
    private var targetAngle = 0f
    private var targetFlipH = false
    private var targetFlipV = false

    // Animated display state
    private var drawAngle = 0f
    private var drawScaleX = 1f
    private var drawScaleY = 1f

    private var cornerMode: CornerMode = CornerMode.AUTO_CROP
    private var compareOriginal: Boolean = false

    private var transformAnimator: ValueAnimator? = null

    private val drawMatrix = Matrix()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bleedScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB8080C18.toInt()
        style = Paint.Style.FILL
    }
    private val frameStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAAFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
    }
    private val checkerPaint: Paint by lazy { createCheckerPaint() }
    private val outRect = RectF()
    private val scrimPath = Path()

    fun setBitmap(bmp: Bitmap?) {
        bitmap = bmp
        invalidate()
    }

    fun hasBitmap(): Boolean = bitmap != null && !(bitmap?.isRecycled ?: true)

    fun setCornerMode(mode: CornerMode) {
        if (cornerMode != mode) {
            cornerMode = mode
            invalidate()
        }
    }

    fun getCornerMode(): CornerMode = cornerMode

    fun setCompareOriginal(showOriginal: Boolean) {
        if (compareOriginal != showOriginal) {
            compareOriginal = showOriginal
            invalidate()
        }
    }

    fun setTransform(angle: Float, flipH: Boolean, flipV: Boolean, animate: Boolean) {
        targetAngle = angle
        targetFlipH = flipH
        targetFlipV = flipV

        val goalSx = if (flipH) -1f else 1f
        val goalSy = if (flipV) -1f else 1f

        transformAnimator?.cancel()
        if (!animate) {
            drawAngle = angle
            drawScaleX = goalSx
            drawScaleY = goalSy
            invalidate()
            return
        }

        val startAngle = drawAngle
        val startSx = drawScaleX
        val startSy = drawScaleY

        transformAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                drawAngle = startAngle + (angle - startAngle) * t
                drawScaleX = startSx + (goalSx - startSx) * t
                drawScaleY = startSy + (goalSy - startSy) * t
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (bmp.isRecycled || width <= 0 || height <= 0) return

        val pad = dp(18f)
        val availW = (width - pad * 2f).coerceAtLeast(1f)
        val availH = (height - pad * 2f).coerceAtLeast(1f)
        val cx = width / 2f
        val cy = height / 2f

        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()

        if (compareOriginal) {
            val fit = min(availW / bw, availH / bh)
            drawMatrix.reset()
            drawMatrix.postTranslate(-bw / 2f, -bh / 2f)
            drawMatrix.postScale(fit, fit)
            drawMatrix.postTranslate(cx, cy)
            canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)
            return
        }

        val (outW, outH) = computeOutputDimensions(bw, bh, drawAngle, cornerMode)
        val rad = Math.toRadians(drawAngle.toDouble())
        val cosA = abs(cos(rad)).toFloat()
        val sinA = abs(sin(rad)).toFloat()
        val fullRotW = bw * cosA + bh * sinA
        val fullRotH = bw * sinA + bh * cosA

        // Fit either the full rotated photo (Fit+Fill modes) or the cropped output box (Auto-Crop)
        val fitScale = if (cornerMode == CornerMode.AUTO_CROP) {
            min(availW / outW, availH / outH) * 0.94f
        } else {
            min(availW / fullRotW, availH / fullRotH)
        }

        val dispOutW = outW * fitScale
        val dispOutH = outH * fitScale
        outRect.set(
            cx - dispOutW / 2f,
            cy - dispOutH / 2f,
            cx + dispOutW / 2f,
            cy + dispOutH / 2f
        )

        // Draw corner fill background inside output bounds for non-AutoCrop modes
        when (cornerMode) {
            CornerMode.TRANSPARENT -> canvas.drawRect(outRect, checkerPaint)
            CornerMode.WHITE -> {
                fillPaint.color = Color.WHITE
                canvas.drawRect(outRect, fillPaint)
            }
            CornerMode.BLACK -> {
                fillPaint.color = Color.BLACK
                canvas.drawRect(outRect, fillPaint)
            }
            CornerMode.AUTO_CROP -> Unit
        }

        // Exact WYSIWYG matrix: center -> rotate -> screen-space flip -> scale -> stage center
        drawMatrix.reset()
        drawMatrix.postTranslate(-bw / 2f, -bh / 2f)
        drawMatrix.postRotate(drawAngle)
        drawMatrix.postScale(drawScaleX, drawScaleY)
        drawMatrix.postScale(fitScale, fitScale)
        drawMatrix.postTranslate(cx, cy)

        canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)

        // For Auto-Crop with non-90° tilt, dim the trimmed bleed outside outRect so user sees exact result!
        val normMod90 = abs(drawAngle % 90f)
        val isTilted = normMod90 > 0.05f && abs(normMod90 - 90f) > 0.05f
        if (cornerMode == CornerMode.AUTO_CROP && isTilted) {
            scrimPath.reset()
            scrimPath.fillType = Path.FillType.EVEN_ODD
            scrimPath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            scrimPath.addRect(outRect, Path.Direction.CCW)
            canvas.drawPath(scrimPath, bleedScrimPaint)
            canvas.drawRect(outRect, frameStrokePaint)
        } else if (cornerMode != CornerMode.AUTO_CROP && isTilted) {
            canvas.drawRect(outRect, frameStrokePaint)
        }
    }

    override fun onDetachedFromWindow() {
        transformAnimator?.cancel()
        transformAnimator = null
        super.onDetachedFromWindow()
    }

    private fun createCheckerPaint(): Paint {
        val cell = dp(8f).toInt().coerceAtLeast(8)
        val tile = Bitmap.createBitmap(cell * 2, cell * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(tile)
        val p1 = Paint().apply { color = 0xFF334155.toInt() }
        val p2 = Paint().apply { color = 0xFF1E293B.toInt() }
        c.drawRect(0f, 0f, cell.toFloat(), cell.toFloat(), p1)
        c.drawRect(cell.toFloat(), cell.toFloat(), cell * 2f, cell * 2f, p1)
        c.drawRect(cell.toFloat(), 0f, cell * 2f, cell.toFloat(), p2)
        c.drawRect(0f, cell.toFloat(), cell.toFloat(), cell * 2f, p2)
        return Paint().apply {
            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    companion object {
        /**
         * Shared exact output dimension math used by BOTH preview and RotateViewModel export!
         */
        fun computeOutputDimensions(
            srcW: Float,
            srcH: Float,
            angleDeg: Float,
            cornerMode: CornerMode
        ): Pair<Float, Float> {
            val norm = ((angleDeg % 360f) + 360f) % 360f
            val nearQuarter = ((norm / 90f).let { kotlin.math.round(it) } * 90f)
            val fineDiff = abs(norm - nearQuarter).let { if (it > 180f) 360f - it else it }
            val swapped = (kotlin.math.round(norm / 90f).toInt() % 2) != 0

            val baseW = if (swapped) srcH else srcW
            val baseH = if (swapped) srcW else srcH

            if (fineDiff < 0.05f) {
                return baseW to baseH
            }

            return if (cornerMode == CornerMode.AUTO_CROP) {
                val rad = Math.toRadians(fineDiff.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val aspectMax = max(baseW / baseH, baseH / baseW)
                val zoomScale = cosA + aspectMax * sinA
                val outW = floor(baseW / zoomScale).coerceAtLeast(1f)
                val outH = floor(baseH / zoomScale).coerceAtLeast(1f)
                outW to outH
            } else {
                val rad = Math.toRadians(norm.toDouble())
                val cosA = abs(cos(rad)).toFloat()
                val sinA = abs(sin(rad)).toFloat()
                val outW = ceil(srcW * cosA + srcH * sinA).coerceAtLeast(1f)
                val outH = ceil(srcW * sinA + srcH * cosA).coerceAtLeast(1f)
                outW to outH
            }
        }
    }
}
