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
import kotlin.math.min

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
    private var rotationAngle = 0f
    private var flipH = false
    private var flipV = false
    private var fitScale = 1f
    private var fitOffsetX = 0f
    private var fitOffsetY = 0f
    private var panX = 0f
    private var panY = 0f
    private var zoomFactor = 1f

    init {
        addView(imageView)
        addView(overlayView)
        setBackgroundColor(Color.BLACK)
    }

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomFactor = (zoomFactor * detector.scaleFactor).coerceIn(0.5f, 8f)
                updateMatrix()
                return true
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent,
                distanceX: Float, distanceY: Float
            ): Boolean {
                panX -= distanceX
                panY -= distanceY
                updateMatrix()
                return true
            }
        })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        val overlayHandled = overlayView.onTouchEvent(event)
        if (!overlayHandled) {
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sourceBitmap?.let { fitBitmap(it) }
    }

    fun setImageUri(context: Context, uri: Uri) {
        val stream = context.contentResolver.openInputStream(uri) ?: return
        val bmp = BitmapFactory.decodeStream(stream)
        stream.close()

        sourceBitmap = bmp
        rotationAngle = 0f
        flipH = false
        flipV = false
        zoomFactor = 1f
        panX = 0f
        panY = 0f

        if (width > 0 && height > 0) fitBitmap(bmp)
        else post { fitBitmap(bmp) }
    }

    fun setAspectRatio(w: Float, h: Float) {
        if (w > 0f && h > 0f) overlayView.setAspectRatio(w, h)
    }

    fun clearAspectRatio() {
        overlayView.clearAspectRatio()
    }

    fun rotateBy(degrees: Float) {
        rotationAngle += degrees
        updateMatrix()
    }

    fun setImageRotation(degrees: Float) {
        rotationAngle = degrees
        updateMatrix()
    }

    fun flipHorizontally() {
        flipH = !flipH
        updateMatrix()
    }

    fun flipVertically() {
        flipV = !flipV
        updateMatrix()
    }

    fun getCroppedBitmap(): Bitmap? {
        val src = sourceBitmap ?: run {
            Log.e("CustomCropView", "getCroppedBitmap: no source bitmap")
            return null
        }

        val cropRect = overlayView.getCropRect()
        Log.d("CustomCropView", "cropRect=$cropRect isEmpty=${cropRect.isEmpty}")
        if (cropRect.isEmpty) return null

        // Invert the image matrix to map from view → bitmap coordinates
        val inverse = Matrix()
        if (!imageMatrix.invert(inverse)) {
            Log.e("CustomCropView", "getCroppedBitmap: matrix not invertible")
            return null
        }

        val pts = floatArrayOf(
            cropRect.left,  cropRect.top,      // top-left
            cropRect.right, cropRect.top,      // top-right
            cropRect.left,  cropRect.bottom,   // bottom-left
            cropRect.right, cropRect.bottom    // bottom-right
        )
        inverse.mapPoints(pts)

        val xs = floatArrayOf(pts[0], pts[2], pts[4], pts[6])
        val ys = floatArrayOf(pts[1], pts[3], pts[5], pts[7])

        val bmpLeft   = xs.min().coerceIn(0f, src.width.toFloat()).toInt()
        val bmpTop    = ys.min().coerceIn(0f, src.height.toFloat()).toInt()
        val bmpRight  = xs.max().coerceIn(0f, src.width.toFloat()).toInt()
        val bmpBottom = ys.max().coerceIn(0f, src.height.toFloat()).toInt()

        val cropW = bmpRight - bmpLeft
        val cropH = bmpBottom - bmpTop

        Log.d("CustomCropView",
            "bmp crop: ($bmpLeft,$bmpTop)-($bmpRight,$bmpBottom) ${cropW}x${cropH}")

        if (cropW <= 0 || cropH <= 0) return null

        return try {
            Bitmap.createBitmap(src, bmpLeft, bmpTop, cropW, cropH)
        } catch (e: Exception) {
            Log.e("CustomCropView", "Bitmap.createBitmap failed", e)
            null
        }
    }

    private fun fitBitmap(bmp: Bitmap) {
        imageView.setImageBitmap(bmp)

        val vw = width.toFloat()
        val vh = height.toFloat()
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()

        fitScale = min(vw / bw, vh / bh)

        fitOffsetX = (vw - bw * fitScale) / 2f
        fitOffsetY = (vh - bh * fitScale) / 2f

        panX = 0f
        panY = 0f
        zoomFactor = 1f

        updateMatrix()

        val halfW = bw * fitScale / 2f
        val halfH = bh * fitScale / 2f
        val imageRect = RectF(
            vw / 2f - halfW,
            vh / 2f - halfH,
            vw / 2f + halfW,
            vh / 2f + halfH
        )
        overlayView.setImageRect(imageRect)
    }

    private fun updateMatrix() {
        val bmp = sourceBitmap ?: return
        val totalScale = fitScale * zoomFactor

        imageMatrix.reset()

        imageMatrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)

        if (flipH) imageMatrix.postScale(-1f, 1f)
        if (flipV) imageMatrix.postScale(1f, -1f)

        imageMatrix.postRotate(rotationAngle)

        imageMatrix.postScale(totalScale, totalScale)

        imageMatrix.postTranslate(
            width / 2f + panX,
            height / 2f + panY
        )

        imageView.imageMatrix = imageMatrix
        imageView.invalidate()
    }
}