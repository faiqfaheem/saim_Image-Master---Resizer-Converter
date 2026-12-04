package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.graphics.scale
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.AspectPreviewView
import com.image.resizer.pixconverter.pixcompressor.app.utils.AvifWriter
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.UniversalImageDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.min

class AspectRatioViewModel(
    application: Application,
    @Suppress("unused") private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "AspectRatioViewModel"
    }

    private val imageRepo = ImageRepository(application)

    data class AspectResult(
        val uri: Uri,
        val fileName: String,
        val width: Int,
        val height: Int,
        val sizeBytes: Long,
        val format: String
    ) {
        val dimensionsLabel: String
            get() = if (width > 0 && height > 0) "$width × $height" else ""
    }

    sealed class DecodeState {
        object Idle : DecodeState()
        object Loading : DecodeState()
        data class Ready(
            val uri: Uri,
            val previewBitmap: Bitmap,
            val blurredBitmap: Bitmap,
            val ambientColor: Int,
            val sourceWidth: Int,
            val sourceHeight: Int
        ) : DecodeState()
        data class Error(val message: String) : DecodeState()
    }

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Progress(val percent: Int) : UiState()
        data class Success(val result: AspectResult) : UiState()
        data class Error(val message: String) : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _decodeState = MutableStateFlow<DecodeState>(DecodeState.Idle)
    val decodeState: StateFlow<DecodeState> = _decodeState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private var decodeJob: Job? = null
    private var saveJob: Job? = null
    private var activePreview: Bitmap? = null
    private var activeBlurred: Bitmap? = null

    fun loadImage(uri: Uri) {
        decodeJob?.cancel()
        _uiState.value = UiState.Idle
        _decodeState.value = DecodeState.Loading

        decodeJob = viewModelScope.launch {
            val context = getApplication<Application>()

            launch {
                runCatching { imageRepo.getImageInfo(uri) }
                    .onSuccess { _imageInfo.value = it }
                    .onFailure { Log.e(TAG, "loadImage metadata failed", it) }
            }

            val loaded = withContext(Dispatchers.IO) {
                val (origW, origH) = UniversalImageDecoder.getDimensions(context, uri)
                val bmp = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 1600)
                    ?: return@withContext null
                val ambient = extractAmbientColor(bmp)
                val blurred = createSmoothBlurredCopy(bmp)
                val w = if (origW > 0) origW else bmp.width
                val h = if (origH > 0) origH else bmp.height
                DecodeState.Ready(uri, bmp, blurred, ambient, w, h)
            }

            if (loaded != null) {
                val prevP = activePreview
                val prevB = activeBlurred
                activePreview = loaded.previewBitmap
                activeBlurred = loaded.blurredBitmap
                _decodeState.value = loaded
                if (prevP != null && prevP !== loaded.previewBitmap && !prevP.isRecycled) prevP.recycle()
                if (prevB != null && prevB !== loaded.blurredBitmap && !prevB.isRecycled) prevB.recycle()
            } else {
                _decodeState.value = DecodeState.Error("Could not decode this image file")
            }
        }
    }

    fun applyAspectRatio(
        sourceUri: Uri,
        ratioW: Float,
        ratioH: Float,
        fillStyle: AspectPreviewView.FillStyle = AspectPreviewView.FillStyle.AUTO,
        fillColor: Int = Color.BLACK,
        cropToFill: Boolean = false,
        cropFocus: AspectPreviewView.CropFocus = AspectPreviewView.CropFocus.CENTER,
        marginPercent: Int = 0,
        cornerPercent: Int = 0,
        format: String = "JPG",
        quality: Int = 92
    ) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching {
                withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    _uiState.value = UiState.Progress(15)

                    val original = UniversalImageDecoder.decodeUri(context, sourceUri, maxDimension = 4096)
                        ?: throw IllegalArgumentException("Could not decode bitmap")

                    _uiState.value = UiState.Progress(35)

                    val origW = original.width
                    val origH = original.height
                    val fmt = format.trim().uppercase()
                    val q = quality.coerceIn(50, 100)
                    val targetRatio = (ratioW / ratioH).coerceIn(0.2f, 5f)
                    val (outW, outH) = AspectPreviewView.computeOutputDimensions(
                        origW, origH, ratioW, ratioH, cropToFill
                    )

                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

                    val output: Bitmap = if (cropToFill) {
                        val srcRect = Rect()
                        AspectPreviewView.computeCropSrcRect(origW, origH, targetRatio, cropFocus, srcRect)
                        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(out)
                        canvas.drawBitmap(original, srcRect, Rect(0, 0, outW, outH), paint)
                        original.recycle()
                        out
                    } else {
                        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(out)

                        // 1. Background fill
                        when (fillStyle) {
                            AspectPreviewView.FillStyle.TRANSPARENT -> {
                                if (fmt == "JPG") canvas.drawColor(Color.WHITE)
                            }
                            AspectPreviewView.FillStyle.BLUR -> {
                                val blurred = createSmoothBlurredCopy(original)
                                val blurSrc = Rect()
                                AspectPreviewView.computeCropSrcRect(
                                    blurred.width, blurred.height, targetRatio,
                                    AspectPreviewView.CropFocus.CENTER, blurSrc
                                )
                                canvas.drawBitmap(blurred, blurSrc, Rect(0, 0, outW, outH), paint)
                                blurred.recycle()
                                canvas.drawColor(0x38000000)
                            }
                            AspectPreviewView.FillStyle.AUTO -> {
                                canvas.drawColor(extractAmbientColor(original))
                            }
                            else -> canvas.drawColor(fillColor)
                        }

                        // 2. Fit foreground photo with optional inner margin & rounded corners
                        val marginFrac = marginPercent.coerceIn(0, 25) / 100f
                        val cornerFrac = cornerPercent.coerceIn(0, 20) / 100f
                        val inset = min(outW, outH) * marginFrac
                        val innerW = (outW - inset * 2f).coerceAtLeast(4f)
                        val innerH = (outH - inset * 2f).coerceAtLeast(4f)
                        val fitScale = min(innerW / origW.toFloat(), innerH / origH.toFloat())
                        val drawW = origW * fitScale
                        val drawH = origH * fitScale
                        val dst = RectF(
                            (outW - drawW) / 2f,
                            (outH - drawH) / 2f,
                            (outW + drawW) / 2f,
                            (outH + drawH) / 2f
                        )
                        val cornerPx = min(drawW, drawH) * cornerFrac

                        // Subtle drop shadow behind framed photo when margin is active
                        if (marginFrac > 0.01f && fillStyle != AspectPreviewView.FillStyle.TRANSPARENT) {
                            val shadowShift = min(outW, outH) * 0.012f
                            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0x38000000
                                style = Paint.Style.FILL
                            }
                            val shadowRect = RectF(
                                dst.left, dst.top + shadowShift,
                                dst.right, dst.bottom + shadowShift
                            )
                            canvas.drawRoundRect(shadowRect, cornerPx, cornerPx, shadowPaint)
                        }

                        if (cornerPx > 0.5f) {
                            canvas.save()
                            val path = Path().apply {
                                addRoundRect(dst, cornerPx, cornerPx, Path.Direction.CW)
                            }
                            canvas.clipPath(path)
                            canvas.drawBitmap(original, null, dst, paint)
                            canvas.restore()
                        } else {
                            canvas.drawBitmap(original, null, dst, paint)
                        }

                        original.recycle()
                        out
                    }

                    _uiState.value = UiState.Progress(65)

                    val (ext, mime) = when (fmt) {
                        "PNG" -> "png" to "image/png"
                        "WEBP" -> "webp" to "image/webp"
                        "AVIF" -> "avif" to "image/avif"
                        else -> "jpg" to "image/jpeg"
                    }

                    val origName = FileUtils.getFileName(context, sourceUri)
                    val outputName = FileUtils.generateOutputFileName(origName, "aspect", ext)
                    val tempFile = File(context.cacheDir, outputName)

                    try {
                        tempFile.outputStream().use { outStream ->
                            when (fmt) {
                                "PNG" -> output.compress(Bitmap.CompressFormat.PNG, 100, outStream)
                                "WEBP" -> {
                                    val webpFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                                        Bitmap.CompressFormat.WEBP_LOSSY
                                    else
                                        @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                                    output.compress(webpFmt, q, outStream)
                                }
                                "AVIF" -> AvifWriter.write(output, outStream, quality = q.coerceAtMost(95))
                                else -> output.compress(Bitmap.CompressFormat.JPEG, q, outStream)
                            }
                            outStream.flush()
                        }
                    } finally {
                        if (!output.isRecycled) output.recycle()
                    }

                    _uiState.value = UiState.Progress(86)

                    val outputUri = insertOutputFile(context, outputName, mime)
                        ?: throw IllegalStateException("MediaStore insert failed")

                    context.contentResolver.openOutputStream(outputUri)?.use { outStream ->
                        FileInputStream(tempFile).use { it.copyTo(outStream) }
                        outStream.flush()
                    } ?: throw IllegalStateException("openOutputStream failed")

                    tempFile.delete()

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        runCatching {
                            context.contentResolver.update(
                                outputUri,
                                ContentValues().apply {
                                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                                },
                                null,
                                null
                            )
                        }
                    }

                    val size = FileUtils.getFileSize(context, outputUri)
                    AspectResult(
                        uri = outputUri,
                        fileName = outputName,
                        width = outW,
                        height = outH,
                        sizeBytes = size,
                        format = fmt
                    )
                }
            }.onSuccess { result ->
                withContext(Dispatchers.Main) {
                    runCatching {
                        PaperUtils.addRecentFile(
                            RecentFile(
                                id = System.currentTimeMillis(),
                                name = result.fileName,
                                uri = result.uri.toString(),
                                originalSize = _imageInfo.value?.size ?: 0L,
                                processedSize = result.sizeBytes,
                                operationType = RecentFile.OperationType.ASPECT,
                                dateProcessed = System.currentTimeMillis()
                            )
                        )
                        PaperUtils.incrementTotalCompressed()
                    }.onFailure { Log.e(TAG, "persist failed", it) }
                }
                _uiState.value = UiState.Success(result)
            }.onFailure { e ->
                Log.e(TAG, "applyAspectRatio failed", e)
                _uiState.value = UiState.Error(e.message ?: "Failed to apply aspect ratio")
            }
        }
    }

    /**
     * Generates a creamy, artifact-free Gaussian-style blurred bitmap at compact resolution
     * (~180px max edge, 3 separable box-blur passes). 95% less RAM & identical on API 28–36!
     */
    private fun createSmoothBlurredCopy(source: Bitmap): Bitmap {
        val maxSide = 180
        val scale = min(maxSide.toFloat() / source.width, maxSide.toFloat() / source.height).coerceAtMost(1f)
        val w = (source.width * scale).toInt().coerceAtLeast(16)
        val h = (source.height * scale).toInt().coerceAtLeast(16)
        val small = source.scale(w, h, filter = true)
        val work = if (small.config == Bitmap.Config.ARGB_8888 && small.isMutable) {
            small
        } else {
            val copy = small.copy(Bitmap.Config.ARGB_8888, true)
            if (small !== source) small.recycle()
            copy
        }
        fastBoxBlur(work, radius = 9, passes = 3)
        return work
    }

    private fun fastBoxBlur(bitmap: Bitmap, radius: Int, passes: Int) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val r = radius.coerceIn(1, min(w, h) / 3)
        val div = r * 2 + 1

        repeat(passes) {
            // Horizontal pass
            for (y in 0 until h) {
                var rSum = 0; var gSum = 0; var bSum = 0
                val row = y * w
                for (i in -r..r) {
                    val c = pixels[row + i.coerceIn(0, w - 1)]
                    rSum += (c shr 16) and 0xFF
                    gSum += (c shr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (x in 0 until w) {
                    temp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val outIdx = (x - r).coerceIn(0, w - 1)
                    val inIdx = (x + r + 1).coerceIn(0, w - 1)
                    val cOut = pixels[row + outIdx]
                    val cIn = pixels[row + inIdx]
                    rSum += ((cIn shr 16) and 0xFF) - ((cOut shr 16) and 0xFF)
                    gSum += ((cIn shr 8) and 0xFF) - ((cOut shr 8) and 0xFF)
                    bSum += (cIn and 0xFF) - (cOut and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var rSum = 0; var gSum = 0; var bSum = 0
                for (i in -r..r) {
                    val c = temp[i.coerceIn(0, h - 1) * w + x]
                    rSum += (c shr 16) and 0xFF
                    gSum += (c shr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (y in 0 until h) {
                    pixels[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val outIdx = (y - r).coerceIn(0, h - 1)
                    val inIdx = (y + r + 1).coerceIn(0, h - 1)
                    val cOut = temp[outIdx * w + x]
                    val cIn = temp[inIdx * w + x]
                    rSum += ((cIn shr 16) and 0xFF) - ((cOut shr 16) and 0xFF)
                    gSum += ((cIn shr 8) and 0xFF) - ((cOut shr 8) and 0xFF)
                    bSum += (cIn and 0xFF) - (cOut and 0xFF)
                }
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Samples the border perimeter of the photo to compute a tasteful, harmonious ambient fill color.
     */
    private fun extractAmbientColor(bitmap: Bitmap): Int {
        val sample = bitmap.scale(24, 24, filter = true)
        var r = 0L; var g = 0L; var b = 0L; var count = 0L
        for (y in 0 until 24) {
            for (x in 0 until 24) {
                if (x <= 2 || x >= 21 || y <= 2 || y >= 21) {
                    val c = sample.getPixel(x, y)
                    if (Color.alpha(c) > 64) {
                        r += Color.red(c)
                        g += Color.green(c)
                        b += Color.blue(c)
                        count++
                    }
                }
            }
        }
        if (sample !== bitmap) sample.recycle()
        if (count == 0L) return Color.parseColor("#1E293B")
        // Subtle softening towards studio richness
        val avgR = (r / count).toInt().coerceIn(0, 255)
        val avgG = (g / count).toInt().coerceIn(0, 255)
        val avgB = (b / count).toInt().coerceIn(0, 255)
        return Color.rgb(avgR, avgG, avgB)
    }

    private fun insertOutputFile(
        context: Application,
        outputName: String,
        mime: String
    ): Uri? {
        val resolver = context.contentResolver
        val picturesCv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, outputName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/Image Master"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val imagesCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        runCatching { resolver.insert(imagesCollection, picturesCv) }.getOrNull()?.let { return it }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val filesCv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, outputName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOCUMENTS}/Image Master"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            return runCatching {
                resolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), filesCv)
            }.getOrNull()
        }
        return null
    }

    fun resetState() {
        _uiState.value = UiState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        decodeJob?.cancel()
        saveJob?.cancel()
        activePreview?.let { if (!it.isRecycled) it.recycle() }
        activeBlurred?.let { if (!it.isRecycled) it.recycle() }
        activePreview = null
        activeBlurred = null
    }
}
