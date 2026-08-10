package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.CompressionResult
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.repository.CompressionRepository
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CompressorViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "CompressorViewModel"
        private const val KEY_QUALITY = "quality"
        private const val KEY_KEEP_METADATA = "keep_metadata"
        private const val KEY_KEEP_ORIGINAL_FORMAT = "keep_original_format"
        private const val DEFAULT_QUALITY = 80
    }

    private val compressionRepo = CompressionRepository(application)
    private val imageRepo = ImageRepository(application)

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Progress(val percent: Int) : UiState()
        data class Success(val result: CompressionResult) : UiState()
        data class Error(val message: String) : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private val _quality = MutableStateFlow(
        savedStateHandle[KEY_QUALITY] ?: DEFAULT_QUALITY
    )
    val quality: StateFlow<Int> = _quality.asStateFlow()

    private val _keepMetadata = MutableStateFlow(
        savedStateHandle[KEY_KEEP_METADATA] ?: true
    )
    val keepMetadata: StateFlow<Boolean> = _keepMetadata.asStateFlow()

    private val _keepOriginalFormat = MutableStateFlow(
        savedStateHandle[KEY_KEEP_ORIGINAL_FORMAT] ?: false
    )
    val keepOriginalFormat: StateFlow<Boolean> = _keepOriginalFormat.asStateFlow()

    private var compressionJob: Job? = null

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { UiState.Loading }
            runCatching { imageRepo.getImageInfo(uri) }
                .onSuccess { info ->
                    _imageInfo.update { info }
                    _uiState.update { UiState.Idle }
                }
                .onFailure { e ->
                    Log.e(TAG, "loadImage failed", e)
                    _uiState.update {
                        UiState.Error(e.message ?: "Failed to load image")
                    }
                }
        }
    }

    fun setQuality(quality: Int) {
        val clamped = quality.coerceIn(1, 100)
        _quality.update { clamped }
        savedStateHandle[KEY_QUALITY] = clamped
    }

    fun setKeepMetadata(keep: Boolean) {
        _keepMetadata.update { keep }
        savedStateHandle[KEY_KEEP_METADATA] = keep
    }

    fun setKeepOriginalFormat(keepFormat: Boolean) {
        _keepOriginalFormat.update { keepFormat }
        savedStateHandle[KEY_KEEP_ORIGINAL_FORMAT] = keepFormat
    }

    fun compressByQuality(sourceUri: Uri) {
        startCompression {
            compressionRepo.compressByQuality(
                sourceUri = sourceUri,
                quality = _quality.value,
                keepMetadata = _keepMetadata.value,
                keepOriginalFormat = _keepOriginalFormat.value,
                onProgress = { percent ->
                    _uiState.update { UiState.Progress(percent) }
                }
            )
        }
    }

    fun compressByTargetKb(sourceUri: Uri, targetKb: Int) {
        startCompression {
            compressionRepo.compressByTargetKb(
                sourceUri = sourceUri,
                targetKb = targetKb,
                keepMetadata = _keepMetadata.value,
                keepOriginalFormat = _keepOriginalFormat.value,
                onProgress = { percent ->
                    _uiState.update { UiState.Progress(percent) }
                }
            )
        }
    }

    private fun startCompression(block: suspend () -> Result<CompressionResult>) {
        compressionJob?.cancel()
        compressionJob = viewModelScope.launch {
            _uiState.update { UiState.Progress(0) }
            val result = runCatching { block() }
                .getOrElse { Result.failure(it) }

            _uiState.update { result.fold(
                    onSuccess = { UiState.Success(it) },
                    onFailure = { e ->
                        Log.e(TAG, "Compression failed", e)
                        UiState.Error(e.message ?: "Compression failed")
                    }
                )
            }
        }
    }

    fun cancel() {
        compressionJob?.cancel()
        compressionJob = null
        _uiState.update { UiState.Idle }
    }

    fun resetState() {
        _uiState.update { UiState.Idle }
    }

    override fun onCleared() {
        super.onCleared()
        compressionJob?.cancel()
    }
}