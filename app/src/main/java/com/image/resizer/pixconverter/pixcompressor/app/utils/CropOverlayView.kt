package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    enum class GridMode { THIRDS, GOLDEN, DIAGONALS, NONE }
    enum class CropShape { RECT, CIRCLE, ROUNDED }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val handleRadius = dp(28f)
    private val cornerLen = dp(22f)
    private val cornerWidth = dp(3.5f)
    private val activeCornerWidth = dp(4.5f)
    private val borderWidth = dp(1.5f)
    private val minCropSize = dp(56f)

    // ─── Paints ───────────────────────────────────────────────────────────────

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3000000.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x5CFFFFFF
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = cornerWidth
        strokeCap = Paint.Cap.ROUND
    }
    private val activeCornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF818CF8.toInt()
        style = Paint.Style.STROKE
        strokeWidth = activeCornerWidth
        strokeCap = Paint.Cap.ROUND
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDDFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        strokeCap = Paint.Cap.ROUND
    }

    // ─── Crop & Image Rects ───────────────────────────────────────────────────

    private val cropRect = RectF()
    private val imageRect = RectF()
    private val maskScrimPath = Path()

    // ─── State ────────────────────────────────────────────────────────────────

    private enum class DragMode {
        NONE, MOVE,
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT,
        TOP, BOTTOM, LEFT, RIGHT
    }

    private var dragMode = DragMode.NONE
    private var lastX = 0f
    private var lastY = 0f

    private var lockedAspect: Float? = null
    private var cropShape: CropShape = CropShape.RECT
    private var gridMode: GridMode = GridMode.THIRDS
    var roundedCornerRatio: Float = 0.22f

    // ─── Callbacks ────────────────────────────────────────────────────────────

    var onCropChanged: ((RectF) -> Unit)? = null

    // ─── Public API ───────────────────────────────────────────────────────────

    fun setImageRect(rect: RectF, preserveCurrentRatio: Boolean = false) {
        imageRect.set(rect)
        if (rect.isEmpty) {
            cropRect.setEmpty()
            invalidate()
            return
        }

        val padX = rect.width() * 0.08f
        val padY = rect.height() * 0.08f
        cropRect.set(rect.left + padX, rect.top + padY, rect.right - padX, rect.bottom - padY)

        if (preserveCurrentRatio && lockedAspect != null) {
            applyAspectRatio()
        }
        invalidate()
        onCropChanged?.invoke(getCropRect())
    }

    fun getCropRect(): RectF = RectF(cropRect)

    fun setGridMode(mode: GridMode) {
        gridMode = mode
        invalidate()
    }

    fun getGridMode(): GridMode = gridMode

    fun cycleGridMode(): GridMode {
        val values = GridMode.entries
        gridMode = values[(gridMode.ordinal + 1) % values.size]
        invalidate()
        return gridMode
    }

    fun setCropShape(shape: CropShape) {
        cropShape = shape
        when (shape) {
            CropShape.CIRCLE, CropShape.ROUNDED -> {
                lockedAspect = 1f
                if (!imageRect.isEmpty) applyAspectRatio()
            }
            CropShape.RECT -> Unit
        }
        invalidate()
        onCropChanged?.invoke(getCropRect())
    }

    fun getCropShape(): CropShape = cropShape

    fun setCircleMode(enabled: Boolean) {
        if (enabled) {
            setCropShape(CropShape.CIRCLE)
        } else if (cropShape == CropShape.CIRCLE) {
            cropShape = CropShape.RECT
            invalidate()
        }
    }

    fun isCircleMode(): Boolean = cropShape == CropShape.CIRCLE

    fun isRoundedMode(): Boolean = cropShape == CropShape.ROUNDED

    fun setAspectRatio(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        if (cropShape != CropShape.RECT && abs(w - h) > 0.001f) {
            cropShape = CropShape.RECT
        }
        lockedAspect = w / h
        if (!imageRect.isEmpty) applyAspectRatio()
        invalidate()
        onCropChanged?.invoke(getCropRect())
    }

    fun clearAspectRatio() {
        cropShape = CropShape.RECT
        lockedAspect = null
        invalidate()
        onCropChanged?.invoke(getCropRect())
    }

    fun cancelActiveDrag() {
        if (dragMode != DragMode.NONE) {
            dragMode = DragMode.NONE
            invalidate()
        }
    }

    private fun applyAspectRatio() {
        val aspect = lockedAspect ?: return
        if (imageRect.isEmpty) return

        val cx = cropRect.centerX().coerceIn(imageRect.left, imageRect.right)
        val cy = cropRect.centerY().coerceIn(imageRect.top, imageRect.bottom)
        val currentArea = max(cropRect.width() * cropRect.height(), imageRect.width() * imageRect.height() * 0.55f)
        var w = sqrt((currentArea * aspect).toDouble()).toFloat()
        var h = w / aspect

        // Clamp cleanly to imageRect while preserving exact aspect ratio
        if (w > imageRect.width()) {
            w = imageRect.width()
            h = w / aspect
        }
        if (h > imageRect.height()) {
            h = imageRect.height()
            w = h * aspect
        }

        val left = (cx - w / 2f).coerceIn(imageRect.left, imageRect.right - w)
        val top = (cy - h / 2f).coerceIn(imageRect.top, imageRect.bottom - h)
        cropRect.set(left, top, left + w, top + h)
    }

    // ─── Draw ─────────────────────────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cropRect.isEmpty) return

        when (cropShape) {
            CropShape.CIRCLE -> {
                maskScrimPath.reset()
                maskScrimPath.fillType = Path.FillType.EVEN_ODD
                maskScrimPath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                val radius = min(cropRect.width(), cropRect.height()) / 2f
                maskScrimPath.addCircle(cropRect.centerX(), cropRect.centerY(), radius, Path.Direction.CCW)
                canvas.drawPath(maskScrimPath, scrimPaint)

                canvas.drawCircle(cropRect.centerX(), cropRect.centerY(), radius, borderPaint)
                drawCorners(canvas)
                return
            }
            CropShape.ROUNDED -> {
                maskScrimPath.reset()
                maskScrimPath.fillType = Path.FillType.EVEN_ODD
                maskScrimPath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                val r = min(cropRect.width(), cropRect.height()) * roundedCornerRatio
                maskScrimPath.addRoundRect(cropRect, r, r, Path.Direction.CCW)
                canvas.drawPath(maskScrimPath, scrimPaint)

                canvas.drawRoundRect(cropRect, r, r, borderPaint)
                drawGrid(canvas)
                drawCorners(canvas)
                return
            }
            CropShape.RECT -> {
                canvas.drawRect(0f, 0f, width.toFloat(), cropRect.top, scrimPaint)
                canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, scrimPaint)
                canvas.drawRect(cropRect.right, cropRect.top, width.toFloat(), cropRect.bottom, scrimPaint)
                canvas.drawRect(0f, cropRect.bottom, width.toFloat(), height.toFloat(), scrimPaint)

                canvas.drawRect(cropRect, borderPaint)
                drawGrid(canvas)
                drawCorners(canvas)
                drawEdges(canvas)
            }
        }
    }

    private fun drawGrid(canvas: Canvas) {
        when (gridMode) {
            GridMode.NONE -> return
            GridMode.THIRDS -> {
                val cw = cropRect.width() / 3f
                val ch = cropRect.height() / 3f
                for (i in 1..2) {
                    canvas.drawLine(cropRect.left + cw * i, cropRect.top, cropRect.left + cw * i, cropRect.bottom, gridPaint)
                    canvas.drawLine(cropRect.left, cropRect.top + ch * i, cropRect.right, cropRect.top + ch * i, gridPaint)
                }
            }
            GridMode.GOLDEN -> {
                // Phi proportions: 0.382 and 0.618
                val w = cropRect.width()
                val h = cropRect.height()
                val x1 = cropRect.left + w * 0.382f
                val x2 = cropRect.left + w * 0.618f
                val y1 = cropRect.top + h * 0.382f
                val y2 = cropRect.top + h * 0.618f
                canvas.drawLine(x1, cropRect.top, x1, cropRect.bottom, gridPaint)
                canvas.drawLine(x2, cropRect.top, x2, cropRect.bottom, gridPaint)
                canvas.drawLine(cropRect.left, y1, cropRect.right, y1, gridPaint)
                canvas.drawLine(cropRect.left, y2, cropRect.right, y2, gridPaint)
            }
            GridMode.DIAGONALS -> {
                canvas.drawLine(cropRect.left, cropRect.top, cropRect.right, cropRect.bottom, gridPaint)
                canvas.drawLine(cropRect.right, cropRect.top, cropRect.left, cropRect.bottom, gridPaint)
                canvas.drawLine(cropRect.centerX(), cropRect.top, cropRect.centerX(), cropRect.bottom, gridPaint)
                canvas.drawLine(cropRect.left, cropRect.centerY(), cropRect.right, cropRect.centerY(), gridPaint)
            }
        }
    }

    private fun drawCorners(canvas: Canvas) {
        drawCorner(canvas, cropRect.left, cropRect.top, 1f, 1f, dragMode == DragMode.TOP_LEFT)
        drawCorner(canvas, cropRect.right, cropRect.top, -1f, 1f, dragMode == DragMode.TOP_RIGHT)
        drawCorner(canvas, cropRect.left, cropRect.bottom, 1f, -1f, dragMode == DragMode.BOTTOM_LEFT)
        drawCorner(canvas, cropRect.right, cropRect.bottom, -1f, -1f, dragMode == DragMode.BOTTOM_RIGHT)
    }

    private fun drawEdges(canvas: Canvas) {
        val mx = cropRect.centerX()
        val my = cropRect.centerY()
        val el = min(cornerLen * 0.65f, min(cropRect.width(), cropRect.height()) * 0.18f)
        canvas.drawLine(mx - el, cropRect.top, mx + el, cropRect.top, if (dragMode == DragMode.TOP) activeCornerPaint else edgePaint)
        canvas.drawLine(mx - el, cropRect.bottom, mx + el, cropRect.bottom, if (dragMode == DragMode.BOTTOM) activeCornerPaint else edgePaint)
        canvas.drawLine(cropRect.left, my - el, cropRect.left, my + el, if (dragMode == DragMode.LEFT) activeCornerPaint else edgePaint)
        canvas.drawLine(cropRect.right, my - el, cropRect.right, my + el, if (dragMode == DragMode.RIGHT) activeCornerPaint else edgePaint)
    }

    private fun drawCorner(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float, active: Boolean) {
        val p = if (active) activeCornerPaint else cornerPaint
        val len = min(cornerLen, min(cropRect.width(), cropRect.height()) * 0.35f)
        canvas.drawLine(x, y, x + dx * len, y, p)
        canvas.drawLine(x, y, x, y + dy * len, p)
    }

    // ─── Touch ────────────────────────────────────────────────────────────────

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cropRect.isEmpty) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragMode = detectHandle(event.x, event.y)
                lastX = event.x
                lastY = event.y
                if (dragMode != DragMode.NONE) invalidate()
                return dragMode != DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragMode == DragMode.NONE) return false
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
                if (dragMode != DragMode.NONE) {
                    dragMode = DragMode.NONE
                    invalidate()
                    return true
                }
                return false
            }
        }
        return false
    }

    private fun detectHandle(x: Float, y: Float): DragMode {
        val r = cropRect
        val h = handleRadius

        // Corners first (highest priority)
        if (near(x, r.left, h) && near(y, r.top, h)) return DragMode.TOP_LEFT
        if (near(x, r.right, h) && near(y, r.top, h)) return DragMode.TOP_RIGHT
        if (near(x, r.left, h) && near(y, r.bottom, h)) return DragMode.BOTTOM_LEFT
        if (near(x, r.right, h) && near(y, r.bottom, h)) return DragMode.BOTTOM_RIGHT

        // Edges (anywhere along edge segment, not just midpoint)
        if (x in (r.left + h)..(r.right - h) && near(y, r.top, h)) return DragMode.TOP
        if (x in (r.left + h)..(r.right - h) && near(y, r.bottom, h)) return DragMode.BOTTOM
        if (y in (r.top + h)..(r.bottom - h) && near(x, r.left, h)) return DragMode.LEFT
        if (y in (r.top + h)..(r.bottom - h) && near(x, r.right, h)) return DragMode.RIGHT

        // Inside rect → move crop window
        if (r.contains(x, y)) return DragMode.MOVE

        return DragMode.NONE
    }

    private fun near(a: Float, b: Float, threshold: Float) = abs(a - b) < threshold

    private fun applyDrag(dx: Float, dy: Float) {
        val aspect = lockedAspect
        val minW = if (aspect != null) max(minCropSize, minCropSize * aspect) else minCropSize
        val minH = if (aspect != null) minW / aspect else minCropSize

        when (dragMode) {
            DragMode.MOVE -> {
                val newL = (cropRect.left + dx).coerceIn(imageRect.left, max(imageRect.left, imageRect.right - cropRect.width()))
                val newT = (cropRect.top + dy).coerceIn(imageRect.top, max(imageRect.top, imageRect.bottom - cropRect.height()))
                cropRect.offsetTo(newL, newT)
                return
            }
            DragMode.TOP_LEFT -> {
                if (aspect == null) {
                    cropRect.left = (cropRect.left + dx).coerceIn(imageRect.left, cropRect.right - minCropSize)
                    cropRect.top = (cropRect.top + dy).coerceIn(imageRect.top, cropRect.bottom - minCropSize)
                } else {
                    val anchorR = cropRect.right
                    val anchorB = cropRect.bottom
                    val maxW = min(anchorR - imageRect.left, (anchorB - imageRect.top) * aspect)
                    val desiredW = (anchorR - (cropRect.left + dx)).coerceIn(minW.coerceAtMost(maxW), maxW)
                    cropRect.left = anchorR - desiredW
                    cropRect.top = anchorB - desiredW / aspect
                }
            }
            DragMode.TOP_RIGHT -> {
                if (aspect == null) {
                    cropRect.right = (cropRect.right + dx).coerceIn(cropRect.left + minCropSize, imageRect.right)
                    cropRect.top = (cropRect.top + dy).coerceIn(imageRect.top, cropRect.bottom - minCropSize)
                } else {
                    val anchorL = cropRect.left
                    val anchorB = cropRect.bottom
                    val maxW = min(imageRect.right - anchorL, (anchorB - imageRect.top) * aspect)
                    val desiredW = ((cropRect.right + dx) - anchorL).coerceIn(minW.coerceAtMost(maxW), maxW)
                    cropRect.right = anchorL + desiredW
                    cropRect.top = anchorB - desiredW / aspect
                }
            }
            DragMode.BOTTOM_LEFT -> {
                if (aspect == null) {
                    cropRect.left = (cropRect.left + dx).coerceIn(imageRect.left, cropRect.right - minCropSize)
                    cropRect.bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minCropSize, imageRect.bottom)
                } else {
                    val anchorR = cropRect.right
                    val anchorT = cropRect.top
                    val maxW = min(anchorR - imageRect.left, (imageRect.bottom - anchorT) * aspect)
                    val desiredW = (anchorR - (cropRect.left + dx)).coerceIn(minW.coerceAtMost(maxW), maxW)
                    cropRect.left = anchorR - desiredW
                    cropRect.bottom = anchorT + desiredW / aspect
                }
            }
            DragMode.BOTTOM_RIGHT -> {
                if (aspect == null) {
                    cropRect.right = (cropRect.right + dx).coerceIn(cropRect.left + minCropSize, imageRect.right)
                    cropRect.bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minCropSize, imageRect.bottom)
                } else {
                    val anchorL = cropRect.left
                    val anchorT = cropRect.top
                    val maxW = min(imageRect.right - anchorL, (imageRect.bottom - anchorT) * aspect)
                    val desiredW = ((cropRect.right + dx) - anchorL).coerceIn(minW.coerceAtMost(maxW), maxW)
                    cropRect.right = anchorL + desiredW
                    cropRect.bottom = anchorT + desiredW / aspect
                }
            }
            DragMode.TOP -> {
                if (aspect == null) {
                    cropRect.top = (cropRect.top + dy).coerceIn(imageRect.top, cropRect.bottom - minCropSize)
                } else {
                    val anchorB = cropRect.bottom
                    val cx = cropRect.centerX()
                    val maxHalfW = min(cx - imageRect.left, imageRect.right - cx)
                    val maxH = min(anchorB - imageRect.top, (maxHalfW * 2f) / aspect)
                    val desiredH = (anchorB - (cropRect.top + dy)).coerceIn(minH.coerceAtMost(maxH), maxH)
                    val hw = desiredH * aspect / 2f
                    cropRect.top = anchorB - desiredH
                    cropRect.left = cx - hw
                    cropRect.right = cx + hw
                }
            }
            DragMode.BOTTOM -> {
                if (aspect == null) {
                    cropRect.bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minCropSize, imageRect.bottom)
                } else {
                    val anchorT = cropRect.top
                    val cx = cropRect.centerX()
                    val maxHalfW = min(cx - imageRect.left, imageRect.right - cx)
                    val maxH = min(imageRect.bottom - anchorT, (maxHalfW * 2f) / aspect)
                    val desiredH = ((cropRect.bottom + dy) - anchorT).coerceIn(minH.coerceAtMost(maxH), maxH)
                    val hw = desiredH * aspect / 2f
                    cropRect.bottom = anchorT + desiredH
                    cropRect.left = cx - hw
                    cropRect.right = cx + hw
                }
            }
            DragMode.LEFT -> {
                if (aspect == null) {
                    cropRect.left = (cropRect.left + dx).coerceIn(imageRect.left, cropRect.right - minCropSize)
                } else {
                    val anchorR = cropRect.right
                    val cy = cropRect.centerY()
                    val maxHalfH = min(cy - imageRect.top, imageRect.bottom - cy)
                    val maxW = min(anchorR - imageRect.left, (maxHalfH * 2f) * aspect)
                    val desiredW = (anchorR - (cropRect.left + dx)).coerceIn(minW.coerceAtMost(maxW), maxW)
                    val hh = desiredW / aspect / 2f
                    cropRect.left = anchorR - desiredW
                    cropRect.top = cy - hh
                    cropRect.bottom = cy + hh
                }
            }
            DragMode.RIGHT -> {
                if (aspect == null) {
                    cropRect.right = (cropRect.right + dx).coerceIn(cropRect.left + minCropSize, imageRect.right)
                } else {
                    val anchorL = cropRect.left
                    val cy = cropRect.centerY()
                    val maxHalfH = min(cy - imageRect.top, imageRect.bottom - cy)
                    val maxW = min(imageRect.right - anchorL, (maxHalfH * 2f) * aspect)
                    val desiredW = ((cropRect.right + dx) - anchorL).coerceIn(minW.coerceAtMost(maxW), maxW)
                    val hh = desiredW / aspect / 2f
                    cropRect.right = anchorL + desiredW
                    cropRect.top = cy - hh
                    cropRect.bottom = cy + hh
                }
            }
            DragMode.NONE -> Unit
        }
    }
}
