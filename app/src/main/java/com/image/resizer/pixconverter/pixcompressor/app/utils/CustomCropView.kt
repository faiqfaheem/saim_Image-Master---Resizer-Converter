package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.util.AttributeSet
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class CustomCropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : FrameLayout(context, attrs, defStyle) {

    val imageView = AppCompatImageView(context).apply {
        scaleType = ImageView.ScaleType.MATRIX
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }

    val overlayView = CropOverlayView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }

    private val imageMatrix = Matrix()
    private var sourceBitmap: Bitmap? = null
    private var quarterRotation = 0f      // multiples of 90°
    private var fineRotation = 0f         // -45°..+45° straighten
    private var flipH = false
    private var flipV = false
    private var fitScale = 1f
    private var panX = 0f
    private var panY = 0f
    private var zoomFactor = 1f
    private var isPinching = false

    /** Live callback whenever cropped output pixel dimensions change (drag, zoom, aspect, rotate). */
    var onCropDimensionsChanged: ((Int, Int) -> Unit)? = null

    init {
        addView(imageView)
        addView(overlayView)
        setBackgroundColor(Color.parseColor("#080C18"))
        overlayView.onCropChanged = { notifyDimensionsChanged() }
    }

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                isPinching = true
                overlayView.cancelActiveDrag()
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomFactor = (zoomFactor * detector.scaleFactor).coerceIn(0.6f, 8f)
                updateMatrix()
                notifyDimensionsChanged()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isPinching = false
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent,
                distanceX: Float, distanceY: Float
            ): Boolean {
                if (isPinching) return false
                panX -= distanceX
                panY -= distanceY
                clampPan()
                updateMatrix()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zoomFactor > 1.05f) {
                    resetPanAndZoom()
                } else {
                    val targetZoom = 2.5f
                    val centerX = width / 2f
                    val centerY = height / 2f
                    val factor = targetZoom / zoomFactor.coerceAtLeast(0.01f)
                    panX = (panX - (e.x - centerX)) * factor + (e.x - centerX) * 0f
                    panY = (panY - (e.y - centerY)) * factor + (e.y - centerY) * 0f
                    zoomFactor = targetZoom
                    clampPan()
                    updateMatrix()
                    notifyDimensionsChanged()
                }
                return true
            }
        })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (sourceBitmap == null) return false
        parent?.requestDisallowInterceptTouchEvent(true)

        // Multi-touch pinch always zooms the photo even if fingers start inside the crop rect
        if (event.pointerCount > 1 || isPinching) {
            overlayView.cancelActiveDrag()
            scaleDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                isPinching = false
            }
            return true
        }

        val overlayHandled = overlayView.onTouchEvent(event)
        if (!overlayHandled) {
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sourceBitmap?.let { fitBitmap(it, preserveRatio = true) }
    }

    /**
     * Preferred fast non-blocking setter: pass an already decoded upright Bitmap from ViewModel (IO thread).
     */
    fun setBitmap(bitmap: Bitmap) {
        sourceBitmap = bitmap
        quarterRotation = 0f
        fineRotation = 0f
        flipH = false
        flipV = false
        zoomFactor = 1f
        panX = 0f
        panY = 0f

        if (width > 0 && height > 0) fitBitmap(bitmap, preserveRatio = false)
        else post { if (sourceBitmap === bitmap) fitBitmap(bitmap, preserveRatio = false) }
    }

    /**
     * Fallback URI loader using UniversalImageDecoder (kept for compatibility).
     */
    fun setImageUri(context: Context, uri: Uri) {
        val bmp = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 3072) ?: return
        setBitmap(bmp)
    }

    fun hasBitmap(): Boolean = sourceBitmap != null && !(sourceBitmap?.isRecycled ?: true)

    fun setCropShape(shape: CropOverlayView.CropShape) {
        overlayView.setCropShape(shape)
        notifyDimensionsChanged()
    }

    fun getCropShape(): CropOverlayView.CropShape = overlayView.getCropShape()

    fun setCircleMode(enabled: Boolean) {
        overlayView.setCircleMode(enabled)
        notifyDimensionsChanged()
    }

    fun isCircleMode(): Boolean = overlayView.isCircleMode()

    fun isRoundedMode(): Boolean = overlayView.isRoundedMode()

    fun needsAlphaTransparency(): Boolean =
        overlayView.getCropShape() != CropOverlayView.CropShape.RECT

    fun cycleGridMode(): CropOverlayView.GridMode = overlayView.cycleGridMode()

    fun getGridMode(): CropOverlayView.GridMode = overlayView.getGridMode()

    fun setAspectRatio(w: Float, h: Float) {
        if (w > 0f && h > 0f) {
            overlayView.setAspectRatio(w, h)
            notifyDimensionsChanged()
        }
    }

    fun clearAspectRatio() {
        overlayView.clearAspectRatio()
        notifyDimensionsChanged()
    }

    fun setRotation(quarterDeg: Float, fineDeg: Float) {
        val prevQuarterSwapped = isQuarterSwapped(quarterRotation)
        quarterRotation = quarterDeg
        fineRotation = fineDeg
        val nowQuarterSwapped = isQuarterSwapped(quarterRotation)

        val bmp = sourceBitmap
        if (bmp != null && prevQuarterSwapped != nowQuarterSwapped && width > 0 && height > 0) {
            fitBitmap(bmp, preserveRatio = true)
        } else {
            updateMatrix()
            notifyDimensionsChanged()
        }
    }

    fun setImageRotation(degrees: Float) {
        setRotation(0f, degrees)
    }

    fun rotateBy(degrees: Float) {
        setRotation(quarterRotation + degrees, fineRotation)
    }

    fun flipHorizontally() {
        flipH = !flipH
        updateMatrix()
    }

    fun flipVertically() {
        flipV = !flipV
        updateMatrix()
    }

    fun resetPanAndZoom() {
        zoomFactor = 1f
        panX = 0f
        panY = 0f
        updateMatrix()
        notifyDimensionsChanged()
    }

    fun resetAllTransforms() {
        quarterRotation = 0f
        fineRotation = 0f
        flipH = false
        flipV = false
        zoomFactor = 1f
        panX = 0f
        panY = 0f
        overlayView.clearAspectRatio()
        sourceBitmap?.let { bmp ->
            if (width > 0 && height > 0) fitBitmap(bmp, preserveRatio = false)
            else post { if (sourceBitmap === bmp) fitBitmap(bmp, preserveRatio = false) }
        }
    }

    /**
     * Exact pixel dimensions the cropped export will produce right now.
     */
    fun getOutputDimensions(): Pair<Int, Int> {
        val src = sourceBitmap ?: return 0 to 0
        if (src.isRecycled) return 0 to 0
        val cropRect = overlayView.getCropRect()
        if (cropRect.isEmpty) return 0 to 0

        val totalScale = (fitScale * zoomFactor).coerceAtLeast(0.01f)
        val rawOutW = (cropRect.width() / totalScale).roundToInt().coerceAtLeast(1)
        val rawOutH = (cropRect.height() / totalScale).roundToInt().coerceAtLeast(1)

        val maxEdge = 4096
        val capRatio = min(1f, min(maxEdge.toFloat() / rawOutW, maxEdge.toFloat() / rawOutH))
        val outW = (rawOutW * capRatio).roundToInt().coerceAtLeast(1)
        val outH = (rawOutH * capRatio).roundToInt().coerceAtLeast(1)

        return if (overlayView.isCircleMode()) {
            val d = min(outW, outH)
            d to d
        } else {
            outW to outH
        }
    }

    /**
     * Compact state signature to prevent accidentally saving exact duplicate crops back-to-back.
     */
    fun getCropSignature(format: String): String {
        val r = overlayView.getCropRect()
        return "${r.left.roundToInt()},${r.top.roundToInt()},${r.right.roundToInt()},${r.bottom.roundToInt()}|" +
            "${quarterRotation.roundToInt()},${fineRotation.roundToInt()}|$flipH,$flipV|" +
            "${(zoomFactor * 100).roundToInt()}|${panX.roundToInt()},${panY.roundToInt()}|" +
            "${overlayView.getCropShape().name}|$format"
    }

    /**
     * Renders the exact WYSIWYG region inside [overlayView]'s crop rect at native bitmap
     * resolution — accurately preserving 90° rotation, fine straightening angle, horizontal &
     * vertical flips, pinch-zoom, pan, and circular / rounded-square transparent masking.
     */
    fun getCroppedBitmap(): Bitmap? {
        val src = sourceBitmap ?: run {
            Log.e("CustomCropView", "getCroppedBitmap: no source bitmap")
            return null
        }
        if (src.isRecycled) return null

        val cropRect = overlayView.getCropRect()
        if (cropRect.isEmpty) return null

        val totalScale = (fitScale * zoomFactor).coerceAtLeast(0.01f)
        val rawOutW = (cropRect.width() / totalScale).roundToInt().coerceAtLeast(1)
        val rawOutH = (cropRect.height() / totalScale).roundToInt().coerceAtLeast(1)

        val maxEdge = 4096
        val capRatio = min(1f, min(maxEdge.toFloat() / rawOutW, maxEdge.toFloat() / rawOutH))
        val outW = (rawOutW * capRatio).roundToInt().coerceAtLeast(1)
        val outH = (rawOutH * capRatio).roundToInt().coerceAtLeast(1)

        return try {
            val scaleToOut = capRatio / totalScale
            val renderMatrix = Matrix(imageMatrix).apply {
                postTranslate(-cropRect.left, -cropRect.top)
                postScale(scaleToOut, scaleToOut)
            }

            val rendered = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(rendered)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, renderMatrix, paint)

            when (overlayView.getCropShape()) {
                CropOverlayView.CropShape.CIRCLE -> {
                    val diameter = min(outW, outH)
                    val circled = Bitmap.createBitmap(diameter, diameter, Bitmap.Config.ARGB_8888)
                    val cCanvas = Canvas(circled)
                    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    cCanvas.drawCircle(diameter / 2f, diameter / 2f, diameter / 2f, maskPaint)
                    maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                    cCanvas.drawBitmap(rendered, (diameter - outW) / 2f, (diameter - outH) / 2f, maskPaint)
                    rendered.recycle()
                    circled
                }
                CropOverlayView.CropShape.ROUNDED -> {
                    val rounded = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val rCanvas = Canvas(rounded)
                    val radius = min(outW, outH) * overlayView.roundedCornerRatio
                    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    rCanvas.drawRoundRect(RectF(0f, 0f, outW.toFloat(), outH.toFloat()), radius, radius, maskPaint)
                    maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                    rCanvas.drawBitmap(rendered, 0f, 0f, maskPaint)
                    rendered.recycle()
                    rounded
                }
                CropOverlayView.CropShape.RECT -> rendered
            }
        } catch (e: Exception) {
            Log.e("CustomCropView", "WYSIWYG crop render failed", e)
            null
        }
    }

    private fun isQuarterSwapped(deg: Float): Boolean {
        val steps = (abs(deg.roundToInt()) / 90) % 2
        return steps == 1
    }

    private fun fitBitmap(bmp: Bitmap, preserveRatio: Boolean) {
        if (bmp.isRecycled) return
        imageView.setImageBitmap(bmp)

        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        val swapped = isQuarterSwapped(quarterRotation)
        val effW = if (swapped) bmp.height.toFloat() else bmp.width.toFloat()
        val effH = if (swapped) bmp.width.toFloat() else bmp.height.toFloat()

        // Slight visual padding around stage edges so corner handles are effortless to grab
        val pad = 16f * resources.displayMetrics.density
        val availW = (vw - pad * 2f).coerceAtLeast(vw * 0.5f)
        val availH = (vh - pad * 2f).coerceAtLeast(vh * 0.5f)
        fitScale = min(availW / effW, availH / effH)

        panX = 0f
        panY = 0f
        zoomFactor = 1f

        updateMatrix()

        val halfW = effW * fitScale / 2f
        val halfH = effH * fitScale / 2f
        val imageRect = RectF(
            vw / 2f - halfW,
            vh / 2f - halfH,
            vw / 2f + halfW,
            vh / 2f + halfH
        )
        overlayView.setImageRect(imageRect, preserveCurrentRatio = preserveRatio)
        notifyDimensionsChanged()
    }

    private fun clampPan() {
        val maxPanX = width * 0.75f * zoomFactor
        val maxPanY = height * 0.75f * zoomFactor
        panX = panX.coerceIn(-maxPanX, maxPanX)
        panY = panY.coerceIn(-maxPanY, maxPanY)
    }

    private fun updateMatrix() {
        val bmp = sourceBitmap ?: return
        if (bmp.isRecycled) return
        val totalScale = fitScale * zoomFactor

        imageMatrix.reset()
        imageMatrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)

        if (flipH) imageMatrix.postScale(-1f, 1f)
        if (flipV) imageMatrix.postScale(1f, -1f)

        imageMatrix.postRotate(quarterRotation + fineRotation)
        imageMatrix.postScale(totalScale, totalScale)
        imageMatrix.postTranslate(width / 2f + panX, height / 2f + panY)

        imageView.imageMatrix = imageMatrix
        imageView.invalidate()
    }

    private fun notifyDimensionsChanged() {
        val (w, h) = getOutputDimensions()
        if (w > 0 && h > 0) {
            onCropDimensionsChanged?.invoke(w, h)
        }
    }
}
