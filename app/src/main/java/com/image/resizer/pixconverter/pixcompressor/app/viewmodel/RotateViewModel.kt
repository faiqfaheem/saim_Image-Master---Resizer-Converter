package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Matrix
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

class RotateViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "RotateViewModel"
    }

    private val imageRepo = ImageRepository(application)

    sealed class UiState {
        object Idle    : UiState()
        object Loading : UiState()
        data class Success(val resultUri: Uri) : UiState()
        data class Error(val message: String)  : UiState()
    }

    private val _uiState    = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _imageInfo  = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private var saveJob: Job? = null

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            runCatching { imageRepo.getImageInfo(uri) }
                .onSuccess { _imageInfo.value = it }
                .onFailure { Log.e(TAG, "loadImage failed", it) }
        }
    }

    fun saveRotated(sourceUri: Uri, angle: Float, flipH: Boolean, flipV: Boolean) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            _uiState.value = UiState.Loading

            runCatching {
                withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()

                    val original = BitmapUtils.decodeSampledBitmap(context, sourceUri)
                        ?: throw IllegalArgumentException("Could not decode bitmap")

                    val matrix = Matrix().apply {
                        postRotate(angle)
                        if (flipH) postScale(-1f, 1f, original.width / 2f, original.height / 2f)
                        if (flipV) postScale(1f, -1f, original.width / 2f, original.height / 2f)
                    }

                    val transformed = Bitmap.createBitmap(
                        original, 0, 0, original.width, original.height, matrix, true)
                    original.recycle()

                    val originalName = FileUtils.getFileName(context, sourceUri)
                    val outputName   = FileUtils.generateOutputFileName(originalName, "rotated", "jpg")

                    val tempFile = File(context.cacheDir, outputName)
                    tempFile.outputStream().use { out ->
                        transformed.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        out.flush()
                    }
                    transformed.recycle()

                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, outputName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH,
                                "${Environment.DIRECTORY_PICTURES}/Image Master")
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

                    val outputUri = context.contentResolver.insert(collection, cv)
                        ?: throw IllegalStateException("MediaStore insert failed")

                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        FileInputStream(tempFile).use { it.copyTo(out) }
                        out.flush()
                    } ?: throw IllegalStateException("openOutputStream failed")
                    tempFile.delete()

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
                                operationType = RecentFile.OperationType.ROTATE,
                                dateProcessed = System.currentTimeMillis()
                            )
                        )
                        PaperUtils.incrementTotalCompressed()
                    }.onFailure { Log.e(TAG, "persist failed", it) }
                }
                _uiState.value = UiState.Success(uri)
            }.onFailure { e ->
                Log.e(TAG, "saveRotated failed", e)
                _uiState.value = UiState.Error(e.message ?: "Save failed")
            }
        }
    }

    fun resetState() { _uiState.value = UiState.Idle }

    override fun onCleared() {
        super.onCleared()
        saveJob?.cancel()
    }
}