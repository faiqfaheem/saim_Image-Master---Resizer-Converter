package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.AvifWriter
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.RotatePreviewView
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
import kotlin.math.roundToInt

class RotateViewModel(
    application: Application,
    @Suppress("unused") private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "RotateViewModel"
    }

    private val imageRepo = ImageRepository(application)

    data class RotateResult(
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
        data class Ready(val uri: Uri, val bitmap: Bitmap, val sourceWidth: Int, val sourceHeight: Int) : DecodeState()
        data class Error(val message: String) : DecodeState()
    }

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Progress(val percent: Int) : UiState()
        data class Success(val result: RotateResult) : UiState()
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
    private var previewBitmap: Bitmap? = null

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

            val pair = withContext(Dispatchers.IO) {
                val (origW, origH) = UniversalImageDecoder.getDimensions(context, uri)
                val bmp = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 2048)
                Triple(bmp, origW, origH)
            }

            val bmp = pair.first
            if (bmp != null) {
                val prev = previewBitmap
                previewBitmap = bmp
                val w = if (pair.second > 0) pair.second else bmp.width
                val h = if (pair.third > 0) pair.third else bmp.height
                _decodeState.value = DecodeState.Ready(uri, bmp, w, h)
                if (prev != null && prev !== bmp && !prev.isRecycled) {
                    prev.recycle()
                }
            } else {
                _decodeState.value = DecodeState.Error("Could not decode this image file")
            }
        }
    }

    fun saveRotated(
        sourceUri: Uri,
        angle: Float,
        flipH: Boolean,
        flipV: Boolean,
        cornerMode: RotatePreviewView.CornerMode = RotatePreviewView.CornerMode.AUTO_CROP,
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

                    // Decode full high-res source (up to 4096px) across all 13+ formats
                    val original = UniversalImageDecoder.decodeUri(context, sourceUri, maxDimension = 4096)
                        ?: throw IllegalArgumentException("Could not decode bitmap")

                    _uiState.value = UiState.Progress(38)

                    val fmt = format.trim().uppercase()
                    val q = quality.coerceIn(50, 100)

                    val (outWf, outHf) = RotatePreviewView.computeOutputDimensions(
                        original.width.toFloat(),
                        original.height.toFloat(),
                        angle,
                        cornerMode
                    )
                    val outW = outWf.roundToInt().coerceAtLeast(1)
                    val outH = outHf.roundToInt().coerceAtLeast(1)

                    val transformed = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(transformed)

                    // Corner fill background (for JPG, never leave transparent pixels black accidentally)
                    when (cornerMode) {
                        RotatePreviewView.CornerMode.WHITE -> canvas.drawColor(Color.WHITE)
                        RotatePreviewView.CornerMode.BLACK -> canvas.drawColor(Color.BLACK)
                        RotatePreviewView.CornerMode.TRANSPARENT -> {
                            if (fmt == "JPG") canvas.drawColor(Color.WHITE)
                        }
                        RotatePreviewView.CornerMode.AUTO_CROP -> Unit
                    }

                    // Exact same matrix as RotatePreviewView: center -> rotate -> screen-space flip -> out center
                    val matrix = Matrix().apply {
                        postTranslate(-original.width / 2f, -original.height / 2f)
                        postRotate(angle)
                        if (flipH || flipV) {
                            postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
                        }
                        postTranslate(outW / 2f, outH / 2f)
                    }

                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(original, matrix, paint)
                    original.recycle()

                    _uiState.value = UiState.Progress(65)

                    val (ext, mime) = when (fmt) {
                        "PNG" -> "png" to "image/png"
                        "WEBP" -> "webp" to "image/webp"
                        "AVIF" -> "avif" to "image/avif"
                        else -> "jpg" to "image/jpeg"
                    }

                    val originalName = FileUtils.getFileName(context, sourceUri)
                    val outputName = FileUtils.generateOutputFileName(originalName, "rotated", ext)
                    val tempFile = File(context.cacheDir, outputName)

                    try {
                        tempFile.outputStream().use { out ->
                            when (fmt) {
                                "PNG" -> transformed.compress(Bitmap.CompressFormat.PNG, 100, out)
                                "WEBP" -> {
                                    val webpFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                                        Bitmap.CompressFormat.WEBP_LOSSY
                                    else
                                        @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                                    transformed.compress(webpFmt, q, out)
                                }
                                "AVIF" -> AvifWriter.write(transformed, out, quality = q.coerceAtMost(95))
                                else -> transformed.compress(Bitmap.CompressFormat.JPEG, q, out)
                            }
                            out.flush()
                        }
                    } finally {
                        if (!transformed.isRecycled) transformed.recycle()
                    }

                    _uiState.value = UiState.Progress(85)

                    val outputUri = insertOutputFile(context, outputName, mime)
                        ?: throw IllegalStateException("MediaStore insert failed")

                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        FileInputStream(tempFile).use { it.copyTo(out) }
                        out.flush()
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
                    RotateResult(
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
                                operationType = RecentFile.OperationType.ROTATE,
                                dateProcessed = System.currentTimeMillis()
                            )
                        )
                        PaperUtils.incrementTotalCompressed()
                    }.onFailure { Log.e(TAG, "persist failed", it) }
                }
                _uiState.value = UiState.Success(result)
            }.onFailure { e ->
                Log.e(TAG, "saveRotated failed", e)
                _uiState.value = UiState.Error(e.message ?: "Save failed")
            }
        }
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
        previewBitmap?.let { if (!it.isRecycled) it.recycle() }
        previewBitmap = null
    }
}
