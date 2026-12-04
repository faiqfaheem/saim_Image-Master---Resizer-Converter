package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.ConversionResult
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.repository.ConversionRepository
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ConverterViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "ConverterViewModel"
        private const val KEY_FORMAT = "target_format"
        private const val KEY_QUALITY = "quality"
    }

    private val conversionRepo = ConversionRepository(application)
    private val imageRepo = ImageRepository(application)

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Progress(val percent: Int) : UiState()
        data class Success(val result: ConversionResult) : UiState()
        data class PdfSuccess(val uris: List<Uri>) : UiState()
        data class Error(val message: String) : UiState()
    }

    sealed class BatchEvent {
        data class FileSuccess(val index: Int, val result: ConversionResult) : BatchEvent()
        data class FileError(val index: Int, val message: String) : BatchEvent()
        data class BatchComplete(val doneCount: Int, val errorCount: Int) : BatchEvent()
        data class PdfMergeComplete(val pdfUri: Uri) : BatchEvent()
        object BatchCancelled : BatchEvent()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private val _batchEvents = MutableSharedFlow<BatchEvent>(extraBufferCapacity = 64)
    val batchEvents = _batchEvents.asSharedFlow()

    private val _targetFormat = MutableStateFlow(
        savedStateHandle[KEY_FORMAT] ?: "JPG"
    )
    val targetFormat: StateFlow<String> = _targetFormat.asStateFlow()

    private val _quality = MutableStateFlow(savedStateHandle[KEY_QUALITY] ?: 90)
    val quality: StateFlow<Int> = _quality.asStateFlow()

    fun setTargetFormat(format: String) {
        _targetFormat.value = format
        savedStateHandle[KEY_FORMAT] = format
    }

    fun setQuality(q: Int) {
        _quality.value = q.coerceIn(1, 100)
        savedStateHandle[KEY_QUALITY] = _quality.value
    }

    private var batchJob: Job? = null

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching { imageRepo.getImageInfo(uri) }
                .onSuccess { _imageInfo.value = it; _uiState.value = UiState.Idle }
                .onFailure { _uiState.value = UiState.Error(it.message ?: "Failed to load") }
        }
    }

    fun convert(sourceUri: Uri, targetWidth: Int? = null, targetHeight: Int? = null) {
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            _uiState.value = UiState.Progress(0)
            conversionRepo.convert(
                sourceUri = sourceUri,
                targetFormat = _targetFormat.value,
                quality = _quality.value,
                width = targetWidth,
                height = targetHeight,
                onProgress = { _uiState.value = UiState.Progress(it) }
            ).fold(
                onSuccess = { _uiState.value = UiState.Success(it) },
                onFailure = { _uiState.value = UiState.Error(it.message ?: "Failed") }
            )
        }
    }

    fun convertBatch(uris: List<Uri>, targetWidth: Int? = null, targetHeight: Int? = null) {
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            var doneCount = 0
            var errorCount = 0

            uris.forEachIndexed { index, uri ->
                _uiState.value = UiState.Progress((index * 100 / uris.size))

                conversionRepo.convert(
                    sourceUri = uri,
                    targetFormat = _targetFormat.value,
                    quality = _quality.value,
                    width = targetWidth,
                    height = targetHeight,
                    onProgress = { percent ->
                        val overall = (index * 100 + percent) / uris.size
                        _uiState.value = UiState.Progress(overall)
                    }
                ).fold(
                    onSuccess = { result ->
                        doneCount++
                        _batchEvents.emit(BatchEvent.FileSuccess(index, result))
                    },
                    onFailure = { e ->
                        errorCount++
                        Log.e(TAG, "Batch file $index failed", e)
                        _batchEvents.emit(
                            BatchEvent.FileError(index, e.message ?: "Failed")
                        )
                    }
                )
            }

            _uiState.value = UiState.Idle
            _batchEvents.emit(BatchEvent.BatchComplete(doneCount, errorCount))
        }
    }

    fun convertBatchToPdf(uris: List<Uri>) {
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            _uiState.value = UiState.Loading

            conversionRepo.convertImagesToPdf(
                sourceUris = uris,
                outputFileName = "merged_${System.currentTimeMillis()}",
                onProgress = { current, total ->
                    if (total > 0) {
                        _uiState.value = UiState.Progress(current * 100 / total)
                    }
                }
            ).fold(
                onSuccess = { pdfUri ->
                    _uiState.value = UiState.Idle
                    _batchEvents.emit(BatchEvent.PdfMergeComplete(pdfUri))
                },
                onFailure = { e ->
                    Log.e(TAG, "convertBatchToPdf failed", e)
                    _uiState.value = UiState.Error(e.message ?: "PDF merge failed")
                    _batchEvents.emit(BatchEvent.BatchCancelled)
                }
            )
        }
    }

    fun convertPdfToImages(pdfUri: Uri, outputFormat: String = "JPG") {
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            _uiState.value = UiState.Progress(0)
            conversionRepo.convertPdfToImages(
                pdfUri = pdfUri,
                quality = _quality.value,
                targetFormat = outputFormat,
                onPageProgress = { current, total ->
                    if (total > 0) {
                        _uiState.value = UiState.Progress((current * 100) / total)
                    }
                }
            ).fold(
                onSuccess = { uris ->
                    _uiState.value = UiState.PdfSuccess(uris)
                },
                onFailure = { e ->
                    Log.e(TAG, "convertPdfToImages failed", e)
                    _uiState.value = UiState.Error(e.message ?: "PDF extraction failed")
                }
            )
        }
    }

    fun cancel() {
        batchJob?.cancel()
        batchJob = null
        _uiState.value = UiState.Idle
        viewModelScope.launch {
            _batchEvents.emit(BatchEvent.BatchCancelled)
        }
    }

    fun resetState() { _uiState.value = UiState.Idle }

    override fun onCleared() {
        super.onCleared()
        batchJob?.cancel()
    }
}