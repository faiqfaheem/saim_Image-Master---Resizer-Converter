package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Live WYSIWYG Aspect Ratio Studio Canvas.
 * Matches AspectRatioViewModel's export 100% pixel-for-pixel across all Android API levels:
 * - Fit (Pad) mode: Auto ambient color, Smooth Blur (pre-blurred centerCrop), Transparent
 *   (checkerboard), or solid studio color fill, plus Inner Margin & Photo Rounded Corners.
 * - Fill (Crop) mode: Zero bars with selectable Crop Focus alignment (Start / Center / End).
 */
class AspectPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class FillStyle(val label: String) {
        AUTO("Auto"),
        BLUR("Blur"),
        TRANSPARENT("Clear"),
        BLACK("Black"),
        WHITE("White"),
        NAVY("Navy"),
        CREAM("Cream"),
        ROSE("Rose")
    }

    enum class CropFocus(val label: String) {
        START("Top / Left"),
        CENTER("Center"),
        END("Bottom / Right")
    }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var sourceBitmap: Bitmap? = null
    private var blurredPreview: Bitmap? = null

    private var targetRatioW = 1f
    private var targetRatioH = 1f
    private var cropToFill = false
    private var fillStyle = FillStyle.AUTO
    private var solidFillColor = Color.BLACK
    private var autoAmbientColor = Color.parseColor("#1E293B")
    private var cropFocus = CropFocus.CENTER
    private var marginFraction = 0f          // 0f..0.22f
    private var cornerRadiusFraction = 0f    // 0f..0.18f

    private val frameRect = RectF()
    private val photoDstRect = RectF()
    private val photoSrcRect = Rect()
    private val blurSrcRect = Rect()
    private val clipPath = Path()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x38000000
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x44FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40000000
        style = Paint.Style.FILL
    }
    private val checkerPaint: Paint by lazy { createCheckerPaint() }

    fun setSourceBitmaps(source: Bitmap?, preBlurred: Bitmap?, ambientColor: Int) {
        sourceBitmap = source
        blurredPreview = preBlurred
        autoAmbientColor = ambientColor
        invalidate()
    }

    fun hasBitmap(): Boolean = sourceBitmap != null && !(sourceBitmap?.isRecycled ?: true)

    fun setTargetRatio(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        targetRatioW = w
        targetRatioH = h
        invalidate()
    }

    fun setCropToFill(fill: Boolean) {
        if (cropToFill != fill) {
            cropToFill = fill
            invalidate()
        }
    }

    fun setFillStyle(style: FillStyle, color: Int) {
        fillStyle = style
        solidFillColor = color
        invalidate()
    }

    fun setCropFocus(focus: CropFocus) {
        if (cropFocus != focus) {
            cropFocus = focus
            invalidate()
        }
    }

    fun setMarginPercent(percent: Int) {
        marginFraction = (percent.coerceIn(0, 25) / 100f)
        invalidate()
    }

    fun setCornerPercent(percent: Int) {
        cornerRadiusFraction = (percent.coerceIn(0, 20) / 100f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val src = sourceBitmap ?: return
        if (src.isRecycled || width <= 0 || height <= 0) return

        val pad = dp(12f)
        val availW = (width - pad * 2f).coerceAtLeast(1f)
        val availH = (height - pad * 2f).coerceAtLeast(1f)
        val ratio = (targetRatioW / targetRatioH).coerceIn(0.2f, 5f)
        val stageRatio = availW / availH

        val frameW: Float
        val frameH: Float
        if (ratio > stageRatio) {
            frameW = availW
            frameH = (availW / ratio).coerceIn(1f, availH)
        } else {
            frameH = availH
            frameW = (availH * ratio).coerceIn(1f, availW)
        }

        val fx = (width - frameW) / 2f
        val fy = (height - frameH) / 2f
        frameRect.set(fx, fy, fx + frameW, fy + frameH)

        canvas.save()
        canvas.clipRect(frameRect)

        if (cropToFill) {
            // Center/Start/End crop — zero letterbox bars
            computeCropSrcRect(src.width, src.height, ratio, cropFocus, photoSrcRect)
            canvas.drawBitmap(src, photoSrcRect, frameRect, bitmapPaint)
        } else {
            // 1. Background fill
            when (fillStyle) {
                FillStyle.TRANSPARENT -> canvas.drawRect(frameRect, checkerPaint)
                FillStyle.BLUR -> {
                    val blurBmp = blurredPreview ?: src
                    if (!blurBmp.isRecycled) {
                        computeCropSrcRect(blurBmp.width, blurBmp.height, ratio, CropFocus.CENTER, blurSrcRect)
                        canvas.drawBitmap(blurBmp, blurSrcRect, frameRect, bitmapPaint)
                        canvas.drawRect(frameRect, blurDimPaint)
                    }
                }
                FillStyle.AUTO -> {
                    fillPaint.color = autoAmbientColor
                    canvas.drawRect(frameRect, fillPaint)
                }
                else -> {
                    fillPaint.color = solidFillColor
                    canvas.drawRect(frameRect, fillPaint)
                }
            }

            // 2. Fit foreground photo with optional studio margin & rounded corners
            val inset = min(frameW, frameH) * marginFraction
            val innerW = (frameW - inset * 2f).coerceAtLeast(4f)
            val innerH = (frameH - inset * 2f).coerceAtLeast(4f)
            val fitScale = min(innerW / src.width.toFloat(), innerH / src.height.toFloat())
            val drawW = src.width * fitScale
            val drawH = src.height * fitScale
            val dx = frameRect.centerX() - drawW / 2f
            val dy = frameRect.centerY() - drawH / 2f
            photoDstRect.set(dx, dy, dx + drawW, dy + drawH)

            val cornerPx = min(drawW, drawH) * cornerRadiusFraction

            // Subtle drop elevation behind framed photo when margin is active
            if (marginFraction > 0.01f && fillStyle != FillStyle.TRANSPARENT) {
                val shadowOffset = dp(3f)
                val shadowRect = RectF(
                    photoDstRect.left,
                    photoDstRect.top + shadowOffset,
                    photoDstRect.right,
                    photoDstRect.bottom + shadowOffset
                )
                canvas.drawRoundRect(shadowRect, cornerPx, cornerPx, shadowPaint)
            }

            if (cornerPx > 0.5f) {
                canvas.save()
                clipPath.reset()
                clipPath.addRoundRect(photoDstRect, cornerPx, cornerPx, Path.Direction.CW)
                canvas.clipPath(clipPath)
                canvas.drawBitmap(src, null, photoDstRect, bitmapPaint)
                canvas.restore()
            } else {
                canvas.drawBitmap(src, null, photoDstRect, bitmapPaint)
            }
        }

        canvas.restore()
        canvas.drawRect(frameRect, borderPaint)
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
        const val MAX_EXPORT_EDGE = 4096

        fun computeCropSrcRect(
            srcW: Int,
            srcH: Int,
            targetRatio: Float,
            focus: CropFocus,
            outRect: Rect
        ) {
            val origRatio = srcW.toFloat() / srcH.toFloat()
            val cropW: Int
            val cropH: Int
            if (origRatio > targetRatio) {
                cropW = (srcH * targetRatio).roundToInt().coerceIn(1, srcW)
                cropH = srcH
            } else {
                cropW = srcW
                cropH = (srcW / targetRatio).roundToInt().coerceIn(1, srcH)
            }
            val maxX = (srcW - cropW).coerceAtLeast(0)
            val maxY = (srcH - cropH).coerceAtLeast(0)
            val x = when (focus) {
                CropFocus.START -> 0
                CropFocus.CENTER -> maxX / 2
                CropFocus.END -> maxX
            }
            val y = when (focus) {
                CropFocus.START -> 0
                CropFocus.CENTER -> maxY / 2
                CropFocus.END -> maxY
            }
            outRect.set(x, y, x + cropW, y + cropH)
        }

        /**
         * Shared safe output dimensions for BOTH telemetry preview and AspectRatioViewModel export.
         * Caps max edge at [MAX_EXPORT_EDGE] to prevent OutOfMemoryError on extreme ratios.
         */
        fun computeOutputDimensions(
            origW: Int,
            origH: Int,
            ratioW: Float,
            ratioH: Float,
            cropToFill: Boolean
        ): Pair<Int, Int> {
            if (origW <= 0 || origH <= 0 || ratioW <= 0f || ratioH <= 0f) return 0 to 0
            val targetRatio = (ratioW / ratioH).coerceIn(0.2f, 5f)
            val origRatio = origW.toFloat() / origH.toFloat()

            val (rawW, rawH) = if (cropToFill) {
                if (origRatio > targetRatio) {
                    (origH * targetRatio).roundToInt().coerceIn(1, origW) to origH
                } else {
                    origW to (origW / targetRatio).roundToInt().coerceIn(1, origH)
                }
            } else {
                if (origRatio > targetRatio) {
                    origW to (origW / targetRatio).roundToInt().coerceAtLeast(1)
                } else {
                    (origH * targetRatio).roundToInt().coerceAtLeast(1) to origH
                }
            }

            val cap = min(1f, min(MAX_EXPORT_EDGE.toFloat() / rawW, MAX_EXPORT_EDGE.toFloat() / rawH))
            return (rawW * cap).roundToInt().coerceAtLeast(1) to (rawH * cap).roundToInt().coerceAtLeast(1)
        }
    }
}
