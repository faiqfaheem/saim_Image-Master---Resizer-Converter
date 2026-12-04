package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Interactive WYSIWYG Resize Preview View.
 * Shows the exact target output aspect frame and FitMode (Crop-to-Fill, White/Black Pad, Stretch),
 * and lets the user drag/pan the image inside the frame when Crop-to-Fill crops an edge.
 */
class ResizePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var bitmap: Bitmap? = null
    private var targetW = 0
    private var targetH = 0
    private var maintainAspect = true
    private var fitMode = ImageResizer.FitMode.CROP_FILL

    var cropBiasX = 0.5f
        private set
    var cropBiasY = 0.5f
        private set

    var onBiasChanged: ((biasX: Float, biasY: Float) -> Unit)? = null
    var onPanAvailabilityChanged: ((canPan: Boolean) -> Unit)? = null
    var onSingleTap: (() -> Unit)? = null

    private val frameRect = RectF()
    private val srcRect = Rect()
    private val dstRect = RectF()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(170, 255, 255, 255)
        strokeWidth = 1.5f * resources.displayMetrics.density
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var isDragging = false

    private var cropWidthPx = 0
    private var cropHeightPx = 0

    fun setImageBitmap(bmp: Bitmap?) {
        bitmap = bmp
        cropBiasX = 0.5f
        cropBiasY = 0.5f
        recomputeGeometry()
        invalidate()
    }

    fun setResizeSpec(
        targetWidth: Int,
        targetHeight: Int,
        maintainAspect: Boolean,
        fitMode: ImageResizer.FitMode
    ) {
        this.targetW = targetWidth
        this.targetH = targetHeight
        this.maintainAspect = maintainAspect
        this.fitMode = fitMode
        recomputeGeometry()
        invalidate()
    }

    fun resetBias() {
        cropBiasX = 0.5f
        cropBiasY = 0.5f
        onBiasChanged?.invoke(cropBiasX, cropBiasY)
        invalidate()
    }

    fun canPan(): Boolean {
        val bmp = bitmap ?: return false
        if (maintainAspect || fitMode != ImageResizer.FitMode.CROP_FILL) return false
        return (bmp.width - cropWidthPx) > 2 || (bmp.height - cropHeightPx) > 2
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeGeometry()
    }

    private fun recomputeGeometry() {
        val bmp = bitmap ?: run {
            onPanAvailabilityChanged?.invoke(false)
            return
        }
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        val pad = 10f * resources.displayMetrics.density
        val availW = (vw - pad * 2f).coerceAtLeast(1f)
        val availH = (vh - pad * 2f).coerceAtLeast(1f)

        val effectiveW = if (targetW > 0) targetW.toFloat() else bmp.width.toFloat()
        val effectiveH = if (targetH > 0) targetH.toFloat() else bmp.height.toFloat()

        val targetRatio = if (maintainAspect) {
            bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
        } else {
            effectiveW / effectiveH.coerceAtLeast(1f)
        }

        val frameW: Float
        val frameH: Float
        if (availW / availH > targetRatio) {
            frameH = availH
            frameW = frameH * targetRatio
        } else {
            frameW = availW
            frameH = frameW / targetRatio
        }

        val left = (vw - frameW) / 2f
        val top = (vh - frameH) / 2f
        frameRect.set(left, top, left + frameW, top + frameH)

        // Compute crop window inside source bitmap for CROP_FILL
        val srcRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
        if (srcRatio > targetRatio) {
            cropWidthPx = (bmp.height * targetRatio).roundToInt().coerceIn(1, bmp.width)
            cropHeightPx = bmp.height
        } else {
            cropWidthPx = bmp.width
            cropHeightPx = (bmp.width / targetRatio).roundToInt().coerceIn(1, bmp.height)
        }

        onPanAvailabilityChanged?.invoke(canPan())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (bmp.isRecycled || frameRect.isEmpty) return

        if (maintainAspect || fitMode == ImageResizer.FitMode.STRETCH) {
            srcRect.set(0, 0, bmp.width, bmp.height)
            canvas.drawBitmap(bmp, srcRect, frameRect, bitmapPaint)
        } else {
            when (fitMode) {
                ImageResizer.FitMode.CROP_FILL -> {
                    val maxLeft = (bmp.width - cropWidthPx).coerceAtLeast(0)
                    val maxTop = (bmp.height - cropHeightPx).coerceAtLeast(0)
                    val srcLeft = (maxLeft * cropBiasX.coerceIn(0f, 1f)).roundToInt().coerceIn(0, maxLeft)
                    val srcTop = (maxTop * cropBiasY.coerceIn(0f, 1f)).roundToInt().coerceIn(0, maxTop)
                    srcRect.set(srcLeft, srcTop, srcLeft + cropWidthPx, srcTop + cropHeightPx)
                    canvas.drawBitmap(bmp, srcRect, frameRect, bitmapPaint)
                }
                ImageResizer.FitMode.PAD_WHITE, ImageResizer.FitMode.PAD_BLACK -> {
                    padPaint.color = if (fitMode == ImageResizer.FitMode.PAD_WHITE) Color.WHITE else Color.BLACK
                    canvas.drawRect(frameRect, padPaint)
                    val srcRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                    val frameRatio = frameRect.width() / frameRect.height().coerceAtLeast(1f)
                    val drawW: Float
                    val drawH: Float
                    if (srcRatio > frameRatio) {
                        drawW = frameRect.width()
                        drawH = drawW / srcRatio
                    } else {
                        drawH = frameRect.height()
                        drawW = drawH * srcRatio
                    }
                    val dl = frameRect.centerX() - drawW / 2f
                    val dt = frameRect.centerY() - drawH / 2f
                    dstRect.set(dl, dt, dl + drawW, dt + drawH)
                    srcRect.set(0, 0, bmp.width, bmp.height)
                    canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
                }
                ImageResizer.FitMode.STRETCH -> {
                    srcRect.set(0, 0, bmp.width, bmp.height)
                    canvas.drawBitmap(bmp, srcRect, frameRect, bitmapPaint)
                }
            }
        }

        canvas.drawRect(frameRect, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bitmap == null) return false
        val pannable = canPan()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                isDragging = false
                if (pannable) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                if (!isDragging && (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop)) {
                    isDragging = true
                }
                if (isDragging && pannable) {
                    val bmp = bitmap ?: return true
                    val maxLeft = (bmp.width - cropWidthPx).coerceAtLeast(0)
                    val maxTop = (bmp.height - cropHeightPx).coerceAtLeast(0)
                    if (maxLeft > 0 && frameRect.width() > 0f) {
                        // Dragging finger right moves crop window left (shows left side)
                        val deltaBiasX = -(dx / frameRect.width()) * (cropWidthPx.toFloat() / maxLeft.toFloat())
                        cropBiasX = (cropBiasX + deltaBiasX).coerceIn(0f, 1f)
                    }
                    if (maxTop > 0 && frameRect.height() > 0f) {
                        val deltaBiasY = -(dy / frameRect.height()) * (cropHeightPx.toFloat() / maxTop.toFloat())
                        cropBiasY = (cropBiasY + deltaBiasY).coerceIn(0f, 1f)
                    }
                    onBiasChanged?.invoke(cropBiasX, cropBiasY)
                    invalidate()
                }
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!isDragging) {
                    performClick()
                    onSingleTap?.invoke()
                }
                isDragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
