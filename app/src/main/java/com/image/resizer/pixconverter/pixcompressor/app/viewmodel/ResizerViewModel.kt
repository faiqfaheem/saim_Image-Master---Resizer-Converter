package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.models.ResizeResult
import com.image.resizer.pixconverter.pixcompressor.app.repository.ImageRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageResizer
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ResizerViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "ResizerViewModel"
        private const val KEY_WIDTH = "target_width"
        private const val KEY_HEIGHT = "target_height"
        private const val KEY_ASPECT = "maintain_aspect"
        private const val KEY_QUALITY = "quality"
        private const val KEY_FORMAT = "output_format"
    }

    private val imageRepo = ImageRepository(application)

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Progress(val percent: Int) : UiState()
        data class Success(val result: ResizeResult) : UiState()
        data class Error(val message: String) : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _imageInfo = MutableStateFlow<ImageInfo?>(null)
    val imageInfo: StateFlow<ImageInfo?> = _imageInfo.asStateFlow()

    private val _presets = MutableStateFlow<List<ImageResizer.ResolutionPreset>>(emptyList())
    val presets: StateFlow<List<ImageResizer.ResolutionPreset>> = _presets.asStateFlow()

    private val _targetWidth = MutableStateFlow(savedStateHandle[KEY_WIDTH] ?: 0)
    val targetWidth: StateFlow<Int> = _targetWidth.asStateFlow()

    private val _targetHeight = MutableStateFlow(savedStateHandle[KEY_HEIGHT] ?: 0)
    val targetHeight: StateFlow<Int> = _targetHeight.asStateFlow()

    private val _maintainAspect = MutableStateFlow(savedStateHandle[KEY_ASPECT] ?: true)
    val maintainAspect: StateFlow<Boolean> = _maintainAspect.asStateFlow()

    private val _quality = MutableStateFlow(savedStateHandle[KEY_QUALITY] ?: 90)
    val quality: StateFlow<Int> = _quality.asStateFlow()

    private val _outputFormat = MutableStateFlow(
        savedStateHandle[KEY_FORMAT] ?: PaperUtils.getDefaultFormat().ifBlank { AppConstants.FORMAT_JPG }
    )
    val outputFormat: StateFlow<String> = _outputFormat.asStateFlow()

    private val _fitMode = MutableStateFlow(ImageResizer.FitMode.CROP_FILL)
    val fitMode: StateFlow<ImageResizer.FitMode> = _fitMode.asStateFlow()

    private val _maxFileSizeKb = MutableStateFlow<Int?>(null)
    val maxFileSizeKb: StateFlow<Int?> = _maxFileSizeKb.asStateFlow()

    private var cropBiasX = 0.5f
    private var cropBiasY = 0.5f

    private var resizeJob: Job? = null

    fun setTargetDimensions(width: Int, height: Int) {
        _targetWidth.value = width.coerceAtLeast(1)
        _targetHeight.value = height.coerceAtLeast(1)
        savedStateHandle[KEY_WIDTH] = _targetWidth.value
        savedStateHandle[KEY_HEIGHT] = _targetHeight.value
    }

    fun setMaintainAspect(maintain: Boolean) {
        _maintainAspect.value = maintain
        savedStateHandle[KEY_ASPECT] = maintain
    }

    fun setQuality(q: Int) {
        _quality.value = q.coerceIn(1, 100)
        savedStateHandle[KEY_QUALITY] = _quality.value
    }

    fun setOutputFormat(format: String) {
        val clean = format.trim().uppercase()
        _outputFormat.value = clean
        savedStateHandle[KEY_FORMAT] = clean
    }

    fun setFitMode(mode: ImageResizer.FitMode) {
        _fitMode.value = mode
    }

    fun setMaxFileSizeKb(kb: Int?) {
        _maxFileSizeKb.value = kb?.takeIf { it >= 10 }
    }

    fun setCropBias(biasX: Float, biasY: Float) {
        cropBiasX = biasX.coerceIn(0f, 1f)
        cropBiasY = biasY.coerceIn(0f, 1f)
    }

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching { imageRepo.getImageInfo(uri) }
                .onSuccess { info ->
                    _imageInfo.value = info
                    _presets.value = ImageResizer.generatePresets(info.width, info.height)
                    setTargetDimensions(info.width, info.height)
                    _uiState.value = UiState.Idle
                }
                .onFailure { e ->
                    Log.e(TAG, "loadImage failed", e)
                    _uiState.value = UiState.Error(e.message ?: "Failed to load image")
                }
        }
    }

    fun resize(sourceUri: Uri) {
        val w = _targetWidth.value
        val h = _targetHeight.value
        if (w <= 0 || h <= 0) {
            _uiState.value = UiState.Error("Invalid dimensions — please enter width & height")
            return
        }
        startResize {
            ImageResizer.resize(
                context = getApplication(),
                sourceUri = sourceUri,
                targetWidth = w,
                targetHeight = h,
                maintainAspect = _maintainAspect.value,
                quality = _quality.value,
                outputFormat = _outputFormat.value,
                fitMode = _fitMode.value,
                maxFileSizeKb = _maxFileSizeKb.value,
                cropBiasX = cropBiasX,
                cropBiasY = cropBiasY,
                onProgress = { _uiState.value = UiState.Progress(it) }
            )
        }
    }

    fun resizeByPercent(sourceUri: Uri, percent: Int) {
        startResize {
            ImageResizer.resizeByPercent(
                context = getApplication(),
                sourceUri = sourceUri,
                percent = percent,
                quality = _quality.value,
                outputFormat = _outputFormat.value,
                maxFileSizeKb = _maxFileSizeKb.value,
                onProgress = { _uiState.value = UiState.Progress(it) }
            )
        }
    }

    private fun startResize(block: suspend () -> ResizeResult) {
        resizeJob?.cancel()
        resizeJob = viewModelScope.launch {
            _uiState.value = UiState.Progress(0)
            runCatching { block() }
                .onSuccess { result ->
                    withContext(Dispatchers.Main) {
                        runCatching {
                            PaperUtils.addRecentFile(
                                RecentFile(
                                    id = System.currentTimeMillis(),
                                    name = result.fileName,
                                    uri = result.resizedUri.toString(),
                                    originalSize = result.originalSize,
                                    processedSize = result.resizedSize,
                                    operationType = RecentFile.OperationType.RESIZE,
                                    dateProcessed = System.currentTimeMillis()
                                )
                            )
                            PaperUtils.incrementTotalResized()
                            PaperUtils.addSavedSpace(result.savedBytes)
                        }.onFailure { e ->
                            Log.e(TAG, "persistResult failed", e)
                        }
                    }
                    _uiState.value = UiState.Success(result)
                }
                .onFailure { e ->
                    Log.e(TAG, "resize failed", e)
                    _uiState.value = UiState.Error(e.message ?: "Resize failed")
                }
        }
    }

    fun cancel() {
        resizeJob?.cancel()
        resizeJob = null
        _uiState.value = UiState.Idle
    }

    fun resetState() { _uiState.value = UiState.Idle }

    override fun onCleared() {
        super.onCleared()
        resizeJob?.cancel()
    }
}
