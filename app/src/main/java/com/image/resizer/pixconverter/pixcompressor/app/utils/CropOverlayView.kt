package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    private val HANDLE_SIZE = 40f        // touch target radius in px
    private val CORNER_LEN = 28f         // visible corner line length in px
    private val CORNER_WIDTH = 4f        // corner stroke width in px
    private val BORDER_WIDTH = 1.5f      // crop rect border width
    private val MIN_CROP_SIZE = 80f      // minimum crop dimension in px
    private val GRID_LINES = 2           // internal grid lines count per axis

    // ─── Paints ───────────────────────────────────────────────────────────────

    private val scrimPaint = Paint().apply {
        color = 0xAA000000.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = BORDER_WIDTH
        isAntiAlias = true
    }
    private val gridPaint = Paint().apply {
        color = 0x55FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 1f
        isAntiAlias = true
    }
    private val cornerPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = CORNER_WIDTH
        strokeCap = Paint.Cap.ROUND
        isAntiAlias = true
    }
    private val edgePaint = Paint().apply {
        color = 0xCCFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = CORNER_WIDTH
        strokeCap = Paint.Cap.ROUND
        isAntiAlias = true
    }

    // ─── Crop rect ────────────────────────────────────────────────────────────

    private val cropRect = RectF()
    private val imageRect = RectF()   // bounds within which crop is constrained

    // ─── Touch ───────────────────────────────────────────────────────────────

    private enum class DragMode {
        NONE, MOVE,
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT,
        TOP, BOTTOM, LEFT, RIGHT
    }

    private var dragMode = DragMode.NONE
    private var lastX = 0f
    private var lastY = 0f

    // ─── Callbacks ───────────────────────────────────────────────────────────

    var onCropChanged: ((RectF) -> Unit)? = null

    // ─── Init ─────────────────────────────────────────────────────────────────

    fun setImageRect(rect: RectF) {
        imageRect.set(rect)
        // Default crop = 80% of image area centered
        val px = rect.width() * 0.1f
        val py = rect.height() * 0.1f
        cropRect.set(rect.left + px, rect.top + py, rect.right - px, rect.bottom - py)
        invalidate()
    }

    fun getCropRect(): RectF = RectF(cropRect)

    /**
     * Sets a fixed aspect ratio. Pass null for free-form.
     */
    private var lockedAspect: Float? = null

    fun setAspectRatio(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        lockedAspect = w / h
        applyAspectRatio()
        invalidate()
    }

    fun clearAspectRatio() {
        lockedAspect = null
        invalidate()
    }

    private fun applyAspectRatio() {
        val aspect = lockedAspect ?: return
        val cx = cropRect.centerX()
        val cy = cropRect.centerY()
        val currentArea = cropRect.width() * cropRect.height()
        val w = Math.sqrt((currentArea * aspect).toDouble()).toFloat()
        val h = w / aspect
        cropRect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        constrainToImage()
    }

    // ─── Draw ─────────────────────────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cropRect.isEmpty) return

        // Dark scrim outside crop rect (4 rectangles)
        canvas.drawRect(0f, 0f, width.toFloat(), cropRect.top, scrimPaint)
        canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, scrimPaint)
        canvas.drawRect(cropRect.right, cropRect.top, width.toFloat(), cropRect.bottom, scrimPaint)
        canvas.drawRect(0f, cropRect.bottom, width.toFloat(), height.toFloat(), scrimPaint)

        // Crop border
        canvas.drawRect(cropRect, borderPaint)

        // Grid lines (rule of thirds)
        val cw = cropRect.width() / (GRID_LINES + 1)
        val ch = cropRect.height() / (GRID_LINES + 1)
        for (i in 1..GRID_LINES) {
            canvas.drawLine(cropRect.left + cw * i, cropRect.top,
                cropRect.left + cw * i, cropRect.bottom, gridPaint)
            canvas.drawLine(cropRect.left, cropRect.top + ch * i,
                cropRect.right, cropRect.top + ch * i, gridPaint)
        }

        // Corner handles
        drawCorner(canvas, cropRect.left, cropRect.top, 1f, 1f)
        drawCorner(canvas, cropRect.right, cropRect.top, -1f, 1f)
        drawCorner(canvas, cropRect.left, cropRect.bottom, 1f, -1f)
        drawCorner(canvas, cropRect.right, cropRect.bottom, -1f, -1f)

        // Edge handles (center of each side)
        val mx = cropRect.centerX()
        val my = cropRect.centerY()
        val el = CORNER_LEN * 0.7f
        canvas.drawLine(mx - el, cropRect.top, mx + el, cropRect.top, edgePaint)
        canvas.drawLine(mx - el, cropRect.bottom, mx + el, cropRect.bottom, edgePaint)
        canvas.drawLine(cropRect.left, my - el, cropRect.left, my + el, edgePaint)
        canvas.drawLine(cropRect.right, my - el, cropRect.right, my + el, edgePaint)
    }

    private fun drawCorner(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float) {
        canvas.drawLine(x, y, x + dx * CORNER_LEN, y, cornerPaint)
        canvas.drawLine(x, y, x, y + dy * CORNER_LEN, cornerPaint)
    }

    // ─── Touch ────────────────────────────────────────────────────────────────

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragMode = detectHandle(event.x, event.y)
                lastX = event.x
                lastY = event.y
                return dragMode != DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                applyDrag(dx, dy)
                lastX = event.x
                lastY = event.y
                invalidate()
                onCropChanged?.invoke(getCropRect())
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragMode = DragMode.NONE
                return true
            }
        }
        return false
    }

    private fun detectHandle(x: Float, y: Float): DragMode {
        val r = cropRect
        val h = HANDLE_SIZE

        // Corners first (priority)
        if (near(x, r.left, h) && near(y, r.top, h)) return DragMode.TOP_LEFT
        if (near(x, r.right, h) && near(y, r.top, h)) return DragMode.TOP_RIGHT
        if (near(x, r.left, h) && near(y, r.bottom, h)) return DragMode.BOTTOM_LEFT
        if (near(x, r.right, h) && near(y, r.bottom, h)) return DragMode.BOTTOM_RIGHT

        // Edges
        if (near(x, r.centerX(), h) && near(y, r.top, h)) return DragMode.TOP
        if (near(x, r.centerX(), h) && near(y, r.bottom, h)) return DragMode.BOTTOM
        if (near(x, r.left, h) && near(y, r.centerY(), h)) return DragMode.LEFT
        if (near(x, r.right, h) && near(y, r.centerY(), h)) return DragMode.RIGHT

        // Inside rect → move
        if (r.contains(x, y)) return DragMode.MOVE

        return DragMode.NONE
    }

    private fun near(a: Float, b: Float, threshold: Float) = abs(a - b) < threshold

    private fun applyDrag(dx: Float, dy: Float) {
        val aspect = lockedAspect
        when (dragMode) {
            DragMode.MOVE -> {
                val newL = (cropRect.left + dx).coerceIn(imageRect.left, imageRect.right - cropRect.width())
                val newT = (cropRect.top + dy).coerceIn(imageRect.top, imageRect.bottom - cropRect.height())
                cropRect.offsetTo(newL, newT)
            }
            DragMode.TOP_LEFT -> {
                cropRect.left = min(cropRect.left + dx, cropRect.right - MIN_CROP_SIZE)
                    .coerceAtLeast(imageRect.left)
                cropRect.top = min(cropRect.top + dy, cropRect.bottom - MIN_CROP_SIZE)
                    .coerceAtLeast(imageRect.top)
                aspect?.let { cropRect.top = cropRect.bottom - cropRect.width() / it }
            }
            DragMode.TOP_RIGHT -> {
                cropRect.right = max(cropRect.right + dx, cropRect.left + MIN_CROP_SIZE)
                    .coerceAtMost(imageRect.right)
                cropRect.top = min(cropRect.top + dy, cropRect.bottom - MIN_CROP_SIZE)
                    .coerceAtLeast(imageRect.top)
                aspect?.let { cropRect.top = cropRect.bottom - cropRect.width() / it }
            }
            DragMode.BOTTOM_LEFT -> {
                cropRect.left = min(cropRect.left + dx, cropRect.right - MIN_CROP_SIZE)
                    .coerceAtLeast(imageRect.left)
                cropRect.bottom = max(cropRect.bottom + dy, cropRect.top + MIN_CROP_SIZE)
                    .coerceAtMost(imageRect.bottom)
                aspect?.let { cropRect.bottom = cropRect.top + cropRect.width() / it }
            }
            DragMode.BOTTOM_RIGHT -> {
                cropRect.right = max(cropRect.right + dx, cropRect.left + MIN_CROP_SIZE)
                    .coerceAtMost(imageRect.right)
                cropRect.bottom = max(cropRect.bottom + dy, cropRect.top + MIN_CROP_SIZE)
                    .coerceAtMost(imageRect.bottom)
                aspect?.let { cropRect.bottom = cropRect.top + cropRect.width() / it }
            }
            DragMode.TOP -> {
                cropRect.top = min(cropRect.top + dy, cropRect.bottom - MIN_CROP_SIZE)
                    .coerceAtLeast(imageRect.top)
                aspect?.let {
                    val cx = cropRect.centerX()
                    val hw = cropRect.height() * it / 2f
                    cropRect.left = cx - hw
                    cropRect.right = cx + hw
                }
            }
            DragMode.BOTTOM -> {
                cropRect.bottom = max(cropRect.bottom + dy, cropRect.top + MIN_CROP_SIZE)
                    .coerceAtMost(imageRect.bottom)
                aspect?.let {
                    val cx = cropRect.centerX()
                    val hw = cropRect.height() * it / 2f
                    cropRect.left = cx - hw
                    cropRect.right = cx + hw
                }
            }
            DragMode.LEFT -> {
                cropRect.left = min(cropRect.left + dx, cropRect.right - MIN_CROP_SIZE)
                    .coerceAtLeast(imageRect.left)
                aspect?.let {
                    val cy = cropRect.centerY()
                    val hh = cropRect.width() / it / 2f
                    cropRect.top = cy - hh
                    cropRect.bottom = cy + hh
                }
            }
            DragMode.RIGHT -> {
                cropRect.right = max(cropRect.right + dx, cropRect.left + MIN_CROP_SIZE)
                    .coerceAtMost(imageRect.right)
                aspect?.let {
                    val cy = cropRect.centerY()
                    val hh = cropRect.width() / it / 2f
                    cropRect.top = cy - hh
                    cropRect.bottom = cy + hh
                }
            }
            DragMode.NONE -> {}
        }
        constrainToImage()
    }

    private fun constrainToImage() {
        cropRect.left = cropRect.left.coerceAtLeast(imageRect.left)
        cropRect.top = cropRect.top.coerceAtLeast(imageRect.top)
        cropRect.right = cropRect.right.coerceAtMost(imageRect.right)
        cropRect.bottom = cropRect.bottom.coerceAtMost(imageRect.bottom)
    }
}