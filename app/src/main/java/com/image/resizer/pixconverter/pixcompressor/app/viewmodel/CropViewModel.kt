package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.CropResult
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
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

class CropViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "CropViewModel"
    }

    private val imageRepo = ImageRepository(application)

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Progress(val percent: Int) : UiState()
        data class Success(val result: CropResult) : UiState()
        data class Error(val message: String) : UiState()
    }

    sealed class DecodeState {
        object Idle : DecodeState()
        object Loading : DecodeState()
        data class Ready(val uri: Uri, val bitmap: Bitmap) : DecodeState()
        data class Error(val message: String) : DecodeState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _decodeState = MutableStateFlow<DecodeState>(DecodeState.Idle)
    val decodeState: StateFlow<DecodeState> = _decodeState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private var decodeJob: Job? = null
    private var cropJob: Job? = null
    private var activeBitmap: Bitmap? = null

    fun loadImage(uri: Uri) {
        decodeJob?.cancel()
        _uiState.value = UiState.Idle
        _decodeState.value = DecodeState.Loading

        decodeJob = viewModelScope.launch {
            val context = getApplication<Application>()
            // Fetch metadata in parallel with universal off-thread bitmap decode
            launch {
                runCatching { imageRepo.getImageInfo(uri) }
                    .onSuccess { _imageInfo.value = it }
                    .onFailure { Log.e(TAG, "loadImage metadata failed", it) }
            }

            val decoded = withContext(Dispatchers.IO) {
                UniversalImageDecoder.decodeUri(context, uri, maxDimension = 3072)
            }

            if (decoded != null) {
                val previous = activeBitmap
                activeBitmap = decoded
                _decodeState.value = DecodeState.Ready(uri, decoded)
                if (previous != null && previous !== decoded && !previous.isRecycled) {
                    // Recycle old bitmap after consumers switch references
                    previous.recycle()
                }
            } else {
                _decodeState.value = DecodeState.Error("Could not decode this image format")
            }
        }
    }

    fun saveCroppedBitmap(
        bitmap: Bitmap,
        sourceUri: Uri,
        format: String = "JPG",
        quality: Int = 92
    ) {
        cropJob?.cancel()
        cropJob = viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching {
                withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    _uiState.value = UiState.Progress(20)

                    val fmt = format.trim().uppercase()
                    val q = quality.coerceIn(50, 100)
                    val croppedW = bitmap.width
                    val croppedH = bitmap.height

                    val (ext, mime) = when (fmt) {
                        "PNG" -> "png" to "image/png"
                        "WEBP" -> "webp" to "image/webp"
                        "AVIF" -> "avif" to "image/avif"
                        else -> "jpg" to "image/jpeg"
                    }

                    val originalName = FileUtils.getFileName(context, sourceUri)
                    val outputName = FileUtils.generateOutputFileName(originalName, "cropped", ext)
                    val tempFile = File(context.cacheDir, outputName)

                    try {
                        tempFile.outputStream().use { out ->
                            when (fmt) {
                                "PNG" -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                "WEBP" -> {
                                    val webpFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                                        Bitmap.CompressFormat.WEBP_LOSSY
                                    else
                                        @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                                    bitmap.compress(webpFmt, q, out)
                                }
                                "AVIF" -> AvifWriter.write(bitmap, out, quality = q.coerceAtMost(95))
                                else -> bitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
                            }
                            out.flush()
                        }
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                    _uiState.value = UiState.Progress(65)

                    val outputUri = insertOutputFile(context, outputName, mime)
                        ?: throw IllegalStateException("MediaStore insert failed")

                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        FileInputStream(tempFile).use { it.copyTo(out) }
                        out.flush()
                    } ?: throw IllegalStateException("openOutputStream failed for $outputUri")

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

                    _uiState.value = UiState.Progress(92)
                    val croppedSize = FileUtils.getFileSize(context, outputUri)

                    CropResult(
                        originalUri = sourceUri,
                        croppedUri = outputUri,
                        croppedSize = croppedSize,
                        croppedWidth = croppedW,
                        croppedHeight = croppedH,
                        fileName = outputName,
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
                                uri = result.croppedUri.toString(),
                                originalSize = _imageInfo.value?.size ?: 0L,
                                processedSize = result.croppedSize,
                                operationType = RecentFile.OperationType.CROP,
                                dateProcessed = System.currentTimeMillis()
                            )
                        )
                        PaperUtils.incrementTotalCompressed()
                    }.onFailure { Log.e(TAG, "persistResult failed", it) }
                }
                _uiState.value = UiState.Success(result)
            }.onFailure { e ->
                Log.e(TAG, "saveCroppedBitmap failed", e)
                _uiState.value = UiState.Error(e.message ?: "Crop failed")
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

        // Fallback to MediaStore.Files for AVIF on older Android versions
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
        cropJob?.cancel()
        activeBitmap?.let { if (!it.isRecycled) it.recycle() }
        activeBitmap = null
    }
}
