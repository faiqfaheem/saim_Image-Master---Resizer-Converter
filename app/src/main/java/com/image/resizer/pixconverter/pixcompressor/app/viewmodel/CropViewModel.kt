package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.CropResult
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private var cropJob: Job? = null

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            runCatching { imageRepo.getImageInfo(uri) }
                .onSuccess { _imageInfo.value = it }
                .onFailure { Log.e(TAG, "loadImage failed", it) }
        }
    }

    fun saveCroppedBitmap(bitmap: Bitmap, sourceUri: Uri) {
        cropJob?.cancel()
        cropJob = viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching {
                withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    _uiState.value = UiState.Progress(20)

                    val originalName = FileUtils.getFileName(context, sourceUri)
                    val outputName =
                        FileUtils.generateOutputFileName(originalName, "cropped", "jpg")

                    val tempFile = java.io.File(context.cacheDir, outputName)
                    tempFile.outputStream().use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        out.flush()
                    }
                    bitmap.recycle()
                    _uiState.value = UiState.Progress(60)

                    val cv = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, outputName)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            put(
                                android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                                "${android.os.Environment.DIRECTORY_PICTURES}/Image Master"
                            )
                            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val collection =
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q)
                            android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI

                    val outputUri = context.contentResolver.insert(collection, cv)
                        ?: throw IllegalStateException("MediaStore insert failed")

                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        java.io.FileInputStream(tempFile).use { it.copyTo(out) }
                        out.flush()
                    } ?: throw IllegalStateException("openOutputStream failed for $outputUri")

                    tempFile.delete()

                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        context.contentResolver.update(
                            outputUri,
                            android.content.ContentValues().apply {
                                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                            }, null, null
                        )
                    }

                    _uiState.value = UiState.Progress(90)

                    val croppedSize = FileUtils.getFileSize(context, outputUri)
                    val (croppedW, croppedH) = FileUtils.getImageDimensions(context, outputUri)

                    CropResult(
                        originalUri = sourceUri, croppedUri = outputUri,
                        croppedSize = croppedSize, croppedWidth = croppedW,
                        croppedHeight = croppedH, fileName = outputName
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

    fun resetState() {
        _uiState.value = UiState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        cropJob?.cancel()
    }
}