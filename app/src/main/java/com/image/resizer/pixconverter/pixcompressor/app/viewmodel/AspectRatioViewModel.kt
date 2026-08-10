package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import com.image.resizer.pixconverter.pixcompressor.app.utils.BitmapUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import androidx.core.graphics.scale

class AspectRatioViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "AspectRatioViewModel"
    }

    private val imageRepo = ImageRepository(application)

    sealed class UiState {
        object Idle    : UiState()
        object Loading : UiState()
        data class Success(val resultUri: Uri) : UiState()
        data class Error(val message: String)  : UiState()
    }

    private val _uiState   = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private var saveJob: Job? = null

    // ─── Load ─────────────────────────────────────────────────────────────────

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            runCatching { imageRepo.getImageInfo(uri) }
                .onSuccess { _imageInfo.value = it }
                .onFailure { Log.e(TAG, "loadImage failed", it) }
        }
    }

    // ─── Apply Aspect Ratio ───────────────────────────────────────────────────

    fun applyAspectRatio(
        sourceUri: Uri,
        ratioW: Float,
        ratioH: Float,
        fillColor: Int = Color.BLACK,
        useBlur: Boolean = false
    ) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching {
                withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()

                    val original = BitmapUtils.decodeSampledBitmap(context, sourceUri)
                        ?: throw IllegalArgumentException("Could not decode bitmap")

                    val origW = original.width
                    val origH = original.height
                    val targetRatio = ratioW / ratioH
                    val origRatio   = origW.toFloat() / origH

                    // Canvas size — add bars to match target ratio
                    val (canvasW, canvasH) = if (origRatio > targetRatio)
                        origW to (origW / targetRatio).toInt()
                    else
                        (origH * targetRatio).toInt() to origH

                    val output = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(output)

                    // Fill background
                    if (useBlur) {
                        val scaled = Bitmap.createScaledBitmap(original, canvasW, canvasH, true)
                        canvas.drawBitmap(scaled, 0f, 0f, null)
                        scaled.recycle()
                        applyBoxBlur(canvas, output, canvasW, canvasH)
                    } else {
                        canvas.drawColor(fillColor)
                    }

                    // Center original on canvas
                    val left = (canvasW - origW) / 2f
                    val top  = (canvasH - origH) / 2f
                    canvas.drawBitmap(original, left, top, null)
                    original.recycle()

                    val origName   = FileUtils.getFileName(context, sourceUri)
                    val outputName = FileUtils.generateOutputFileName(origName, "aspect", "jpg")

                    // Step 1 — write to cacheDir (avoids FileNotFoundException)
                    val tempFile = File(context.cacheDir, outputName)
                    tempFile.outputStream().use { out ->
                        output.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        out.flush()
                    }
                    output.recycle()

                    // Step 2 — insert MediaStore entry with IS_PENDING=1
                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, outputName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH,
                                "${Environment.DIRECTORY_PICTURES}/ImageTool")
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

                    val outputUri = context.contentResolver.insert(collection, cv)
                        ?: throw IllegalStateException("MediaStore insert failed")

                    // Step 3 — copy bytes from temp → MediaStore
                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        FileInputStream(tempFile).use { it.copyTo(out) }
                        out.flush()
                    } ?: throw IllegalStateException("openOutputStream failed")

                    tempFile.delete()

                    // Step 4 — clear IS_PENDING
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        context.contentResolver.update(outputUri,
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.IS_PENDING, 0)
                            }, null, null)
                    }

                    Pair(outputUri, outputName)
                }
            }.onSuccess { (uri, name) ->
                withContext(Dispatchers.Main) {
                    runCatching {
                        val size = FileUtils.getFileSize(getApplication(), uri)
                        PaperUtils.addRecentFile(
                            RecentFile(
                                id            = System.currentTimeMillis(),
                                name          = name,
                                uri           = uri.toString(),
                                originalSize  = _imageInfo.value?.size ?: 0L,
                                processedSize = size,
                                operationType = RecentFile.OperationType.ASPECT,
                                dateProcessed = System.currentTimeMillis()
                            )
                        )
                        PaperUtils.incrementTotalCompressed()
                    }.onFailure { Log.e(TAG, "persist failed", it) }
                }
                _uiState.value = UiState.Success(uri)
            }.onFailure { e ->
                Log.e(TAG, "applyAspectRatio failed", e)
                _uiState.value = UiState.Error(e.message ?: "Failed to apply aspect ratio")
            }
        }
    }

    // ─── Box blur fill ────────────────────────────────────────────────────────

    private fun applyBoxBlur(canvas: Canvas, bmp: Bitmap, w: Int, h: Int) {
        val paint = Paint().apply { alpha = 180 }
        repeat(3) {
            val small  = bmp.scale(w / 8, h / 8)
            val scaled = small.scale(w, h)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
            small.recycle()
            scaled.recycle()
        }
    }

    fun resetState() { _uiState.value = UiState.Idle }

    override fun onCleared() {
        super.onCleared()
        saveJob?.cancel()
    }
}