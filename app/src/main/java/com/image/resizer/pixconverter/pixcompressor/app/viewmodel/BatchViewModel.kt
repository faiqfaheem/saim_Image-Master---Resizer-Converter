package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.CompressionRepository
import com.image.resizer.pixconverter.pixcompressor.app.repository.ConversionRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.BitmapUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageResizer
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

class BatchViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "BatchViewModel"
        const val OP_COMPRESS = 0
        const val OP_CONVERT  = 1
        const val OP_RESIZE   = 2
    }

    private val compressionRepo = CompressionRepository(getApplication())
    private val conversionRepo  = ConversionRepository(getApplication())

    // ─── UI State ─────────────────────────────────────────────────────────────

    sealed class UiState {
        object Idle    : UiState()
        object Loading : UiState()
        data class Progress(val current: Int, val total: Int) : UiState()
        data class Done(val doneCount: Int, val errorCount: Int) : UiState()
        data class Error(val message: String) : UiState()
    }

    sealed class FileEvent {
        data class Started(val index: Int) : FileEvent()
        data class Success(val index: Int) : FileEvent()
        data class Failed(val index: Int, val reason: String) : FileEvent()
    }

    private val _uiState    = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _fileEvents = MutableSharedFlow<FileEvent>(extraBufferCapacity = 64)
    val fileEvents = _fileEvents.asSharedFlow()

    // ─── Settings ─────────────────────────────────────────────────────────────

    private val _operation     = MutableStateFlow(OP_COMPRESS)
    val operation: StateFlow<Int> = _operation.asStateFlow()

    private val _quality       = MutableStateFlow(80)
    val quality: StateFlow<Int> = _quality.asStateFlow()

    private val _targetFormat  = MutableStateFlow("JPG")
    val targetFormat: StateFlow<String> = _targetFormat.asStateFlow()

    private val _resizePercent = MutableStateFlow(50)
    val resizePercent: StateFlow<Int> = _resizePercent.asStateFlow()

    private val _keepMetadata  = MutableStateFlow(true)
    val keepMetadata: StateFlow<Boolean> = _keepMetadata.asStateFlow()

    fun setOperation(op: Int)         { _operation.value = op }
    fun setQuality(q: Int)            { _quality.value = q.coerceIn(1, 100) }
    fun setTargetFormat(f: String)    { _targetFormat.value = f.trim().uppercase() }
    fun setResizePercent(p: Int)      { _resizePercent.value = p.coerceIn(10, 200) }
    fun setKeepMetadata(keep: Boolean){ _keepMetadata.value = keep }

    // ─── Batch Processing ─────────────────────────────────────────────────────

    private var batchJob: Job? = null

    fun startBatch(uris: List<Uri>) {
        if (uris.isEmpty()) return
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            _uiState.value = UiState.Loading
            var doneCount  = 0
            var errorCount = 0

            uris.forEachIndexed { index, uri ->
                _uiState.value = UiState.Progress(index + 1, uris.size)
                _fileEvents.emit(FileEvent.Started(index))

                runCatching {
                    when (_operation.value) {
                        OP_COMPRESS -> processCompress(uri)
                        OP_CONVERT  -> processConvert(uri)
                        OP_RESIZE   -> processResize(uri)
                        else        -> processCompress(uri)
                    }
                }.fold(
                    onSuccess = {
                        doneCount++
                        _fileEvents.emit(FileEvent.Success(index))
                    },
                    onFailure = { e ->
                        errorCount++
                        Log.e(TAG, "Batch file $index failed", e)
                        _fileEvents.emit(
                            FileEvent.Failed(index, e.message ?: "Failed")
                        )
                    }
                )
            }

            _uiState.value = UiState.Done(doneCount, errorCount)
        }
    }

    fun cancel() {
        batchJob?.cancel()
        batchJob = null
        _uiState.value = UiState.Idle
    }

    // ─── Operation: Compress ──────────────────────────────────────────────────

    private suspend fun processCompress(uri: Uri) {
        compressionRepo.compressByQuality(
            sourceUri    = uri,
            quality      = _quality.value,
            keepMetadata = _keepMetadata.value
        ).getOrThrow()
    }

    // ─── Operation: Convert ───────────────────────────────────────────────────

    private suspend fun processConvert(uri: Uri) {
        conversionRepo.convert(
            sourceUri    = uri,
            targetFormat = _targetFormat.value,
            quality      = _quality.value
        ).getOrThrow()
    }

    // ─── Operation: Resize ────────────────────────────────────────────────────

    /**
     * Resizes [uri] by [_resizePercent] using the 4-step temp file pattern
     * to avoid FileNotFoundException on MediaStore URIs.
     */
    private suspend fun processResize(uri: Uri) {
        withContext(Dispatchers.IO) {
            val context = getApplication<Application>()

            val bitmap = BitmapUtils.decodeSampledBitmap(context, uri)
                ?: throw IllegalArgumentException("Could not decode bitmap: $uri")

            val newW = (bitmap.width  * _resizePercent.value / 100f).toInt().coerceAtLeast(1)
            val newH = (bitmap.height * _resizePercent.value / 100f).toInt().coerceAtLeast(1)

            val resized = android.graphics.Bitmap.createScaledBitmap(bitmap, newW, newH, true)
            bitmap.recycle()

            val originalName = FileUtils.getFileName(context, uri)
            val outputName   = FileUtils.generateOutputFileName(originalName, "resized", "jpg")

            // Step 1 — write to cacheDir
            val tempFile = File(context.cacheDir, outputName)
            tempFile.outputStream().use { out ->
                resized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
            }
            resized.recycle()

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

            // Step 3 — copy bytes
            context.contentResolver.openOutputStream(outputUri)?.use { out ->
                FileInputStream(tempFile).use { it.copyTo(out) }
                out.flush()
            } ?: throw IllegalStateException("openOutputStream failed for $outputUri")

            tempFile.delete()

            // Step 4 — clear IS_PENDING
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(outputUri,
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }, null, null)
            }

            // Persist to recent files
            withContext(Dispatchers.Main) {
                runCatching {
                    val size = FileUtils.getFileSize(context, outputUri)
                    PaperUtils.addRecentFile(
                        RecentFile(
                            id            = System.currentTimeMillis(),
                            name          = outputName,
                            uri           = outputUri.toString(),
                            originalSize  = FileUtils.getFileSize(context, uri),
                            processedSize = size,
                            operationType = RecentFile.OperationType.RESIZE,
                            dateProcessed = System.currentTimeMillis()
                        )
                    )
                    PaperUtils.incrementTotalResized()
                }.onFailure { Log.e(TAG, "persist resize failed", it) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        batchJob?.cancel()
    }
}