package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.graphics.scale
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.CompressionRepository
import com.image.resizer.pixconverter.pixcompressor.app.repository.ConversionRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.AspectPreviewView
import com.image.resizer.pixconverter.pixcompressor.app.utils.AvifWriter
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.UniversalImageDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class BatchViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "BatchViewModel"
        const val OP_COMPRESS = 0
        const val OP_CONVERT  = 1
        const val OP_RESIZE   = 2
        const val OP_ROTATE   = 3
        const val OP_ASPECT   = 4

        const val ROTATE_CW_90  = 0
        const val ROTATE_CCW_90 = 1
        const val ROTATE_180    = 2
        const val FLIP_H        = 3
        const val FLIP_V        = 4

        const val RESIZE_MODE_PERCENT  = 0
        const val RESIZE_MODE_MAX_EDGE = 1
        const val RESIZE_MODE_EXACT    = 2

        const val FIT_CROP_FILL = 0
        const val FIT_PAD_WHITE = 1
        const val FIT_PAD_BLACK = 2

        const val ASPECT_FILL_AUTO  = 0
        const val ASPECT_FILL_BLUR  = 1
        const val ASPECT_FILL_WHITE = 2
        const val ASPECT_FILL_BLACK = 3
        const val ASPECT_FILL_CROP  = 4
    }

    private val compressionRepo = CompressionRepository(getApplication())
    private val conversionRepo  = ConversionRepository(getApplication())

    // ─── UI State ─────────────────────────────────────────────────────────────

    sealed class UiState {
        object Idle    : UiState()
        object Loading : UiState()
        data class Progress(val current: Int, val total: Int) : UiState()
        data class Done(
            val doneCount: Int,
            val errorCount: Int,
            val totalOriginalBytes: Long = 0L,
            val totalProcessedBytes: Long = 0L,
            val outputUris: List<Uri> = emptyList(),
            val isMergedPdf: Boolean = false
        ) : UiState()
        data class Error(val message: String) : UiState()
    }

    sealed class FileEvent {
        data class Started(val index: Int) : FileEvent()
        data class Success(val index: Int, val outputUri: Uri, val processedBytes: Long) : FileEvent()
        data class Failed(val index: Int, val reason: String) : FileEvent()
    }

    private val _uiState    = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _fileEvents = MutableSharedFlow<FileEvent>(extraBufferCapacity = 128)
    val fileEvents = _fileEvents.asSharedFlow()

    // ─── Settings ─────────────────────────────────────────────────────────────

    private val _operation          = MutableStateFlow(OP_COMPRESS)
    val operation: StateFlow<Int>   = _operation.asStateFlow()

    // Shared optional custom filename prefix (e.g. "insta" -> insta_001.jpg)
    private val _customPrefix       = MutableStateFlow("")
    val customPrefix: StateFlow<String> = _customPrefix.asStateFlow()

    // Shared output format for Resize, Rotate & Aspect (JPG / PNG / WEBP / AVIF)
    private val _exportFormat       = MutableStateFlow(
        PaperUtils.getSettings().defaultFormat.uppercase()
            .takeIf { it in listOf("JPG", "PNG", "WEBP", "AVIF") } ?: "JPG"
    )
    val exportFormat: StateFlow<String> = _exportFormat.asStateFlow()

    // Compress settings
    private val _compressQuality    = MutableStateFlow(80)
    val compressQuality: StateFlow<Int> = _compressQuality.asStateFlow()

    private val _useTargetKb        = MutableStateFlow(false)
    val useTargetKb: StateFlow<Boolean> = _useTargetKb.asStateFlow()

    private val _targetKb           = MutableStateFlow(300)
    val targetKb: StateFlow<Int>    = _targetKb.asStateFlow()

    private val _keepMetadata       = MutableStateFlow(true)
    val keepMetadata: StateFlow<Boolean> = _keepMetadata.asStateFlow()

    private val _keepOriginalFormat = MutableStateFlow(false)
    val keepOriginalFormat: StateFlow<Boolean> = _keepOriginalFormat.asStateFlow()

    // Convert settings
    private val _targetFormat       = MutableStateFlow("JPG")
    val targetFormat: StateFlow<String> = _targetFormat.asStateFlow()

    private val _convertQuality     = MutableStateFlow(90)
    val convertQuality: StateFlow<Int> = _convertQuality.asStateFlow()

    private val _mergePdf           = MutableStateFlow(true)
    val mergePdf: StateFlow<Boolean> = _mergePdf.asStateFlow()

    // Resize settings
    private val _resizeSubMode      = MutableStateFlow(RESIZE_MODE_PERCENT)
    val resizeSubMode: StateFlow<Int> = _resizeSubMode.asStateFlow()

    private val _resizePercent      = MutableStateFlow(50)
    val resizePercent: StateFlow<Int> = _resizePercent.asStateFlow()

    private val _resizeMaxEdge      = MutableStateFlow(1080)
    val resizeMaxEdge: StateFlow<Int> = _resizeMaxEdge.asStateFlow()

    private val _resizeExactW       = MutableStateFlow(1080)
    val resizeExactW: StateFlow<Int> = _resizeExactW.asStateFlow()

    private val _resizeExactH       = MutableStateFlow(1080)
    val resizeExactH: StateFlow<Int> = _resizeExactH.asStateFlow()

    private val _resizeExactFitMode = MutableStateFlow(FIT_CROP_FILL)
    val resizeExactFitMode: StateFlow<Int> = _resizeExactFitMode.asStateFlow()

    // Rotate settings
    private val _rotateAction       = MutableStateFlow(ROTATE_CW_90)
    val rotateAction: StateFlow<Int> = _rotateAction.asStateFlow()

    // Aspect Ratio settings (5th Batch Mode!)
    private val _aspectLabel        = MutableStateFlow("1:1")
    val aspectLabel: StateFlow<String> = _aspectLabel.asStateFlow()

    private val _aspectW            = MutableStateFlow(1f)
    private val _aspectH            = MutableStateFlow(1f)

    private val _aspectFillStyle    = MutableStateFlow(ASPECT_FILL_AUTO)
    val aspectFillStyle: StateFlow<Int> = _aspectFillStyle.asStateFlow()

    fun setOperation(op: Int)                { _operation.value = op }
    fun setCustomPrefix(prefix: String)      { _customPrefix.value = prefix.trim().replace(Regex("[^a-zA-Z0-9_-]"), "") }
    fun setExportFormat(fmt: String)         { _exportFormat.value = fmt.trim().uppercase() }
    fun setCompressQuality(q: Int)           { _compressQuality.value = q.coerceIn(1, 100) }
    fun setUseTargetKb(use: Boolean)         { _useTargetKb.value = use }
    fun setTargetKb(kb: Int)                 { _targetKb.value = kb.coerceIn(10, 50_000) }
    fun setKeepMetadata(keep: Boolean)       { _keepMetadata.value = keep }
    fun setKeepOriginalFormat(keep: Boolean) { _keepOriginalFormat.value = keep }
    fun setTargetFormat(f: String)           { _targetFormat.value = f.trim().uppercase() }
    fun setConvertQuality(q: Int)            { _convertQuality.value = q.coerceIn(1, 100) }
    fun setMergePdf(merge: Boolean)          { _mergePdf.value = merge }
    fun setResizeSubMode(mode: Int)          { _resizeSubMode.value = mode }
    fun setResizePercent(p: Int)             { _resizePercent.value = p.coerceIn(10, 200) }
    fun setResizeMaxEdge(px: Int)            { _resizeMaxEdge.value = px.coerceIn(100, 8192) }
    fun setResizeExactDims(w: Int, h: Int)   {
        _resizeExactW.value = w.coerceIn(16, 4096)
        _resizeExactH.value = h.coerceIn(16, 4096)
    }
    fun setResizeExactFitMode(mode: Int)     { _resizeExactFitMode.value = mode }
    fun setRotateAction(action: Int)         { _rotateAction.value = action }
    fun setAspectPreset(label: String, w: Float, h: Float) {
        _aspectLabel.value = label
        _aspectW.value = w
        _aspectH.value = h
    }
    fun setAspectFillStyle(style: Int)       { _aspectFillStyle.value = style }

    // ─── Batch Processing ─────────────────────────────────────────────────────

    private var batchJob: Job? = null

    private data class ItemOutcome(
        val outputUri: Uri,
        val originalBytes: Long,
        val processedBytes: Long
    )

    /**
     * Runs the active batch operation across [indexedUris] (queueIndex -> Uri).
     * Supports both full runs and partial "Retry Failed" runs cleanly!
     */
    fun startBatchIndexed(indexedUris: List<Pair<Int, Uri>>) {
        if (indexedUris.isEmpty()) return
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            _uiState.value = UiState.Loading
            val ctx = getApplication<Application>()
            val uris = indexedUris.map { it.second }

            // Special path: Merge all images into 1 multi-page PDF
            if (_operation.value == OP_CONVERT && _targetFormat.value == "PDF" && _mergePdf.value && uris.size > 1) {
                val origTotal = withContext(Dispatchers.IO) {
                    uris.sumOf { FileUtils.getFileSize(ctx, it) }
                }
                indexedUris.forEach { (idx, _) -> _fileEvents.emit(FileEvent.Started(idx)) }
                try {
                    val baseName = _customPrefix.value.ifEmpty { "batch_merged" }
                    val pdfUri = conversionRepo.convertImagesToPdf(
                        sourceUris = uris,
                        outputFileName = "${baseName}_${System.currentTimeMillis()}",
                        onProgress = { cur, total ->
                            _uiState.value = UiState.Progress(cur.coerceAtMost(total), total)
                        }
                    ).getOrThrow()
                    val pdfSize = withContext(Dispatchers.IO) { FileUtils.getFileSize(ctx, pdfUri) }
                    indexedUris.forEach { (idx, _) -> _fileEvents.emit(FileEvent.Success(idx, pdfUri, pdfSize)) }
                    _uiState.value = UiState.Done(
                        doneCount = uris.size,
                        errorCount = 0,
                        totalOriginalBytes = origTotal,
                        totalProcessedBytes = pdfSize,
                        outputUris = listOf(pdfUri),
                        isMergedPdf = true
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.e(TAG, "Batch PDF merge failed", e)
                    indexedUris.forEach { (idx, _) -> _fileEvents.emit(FileEvent.Failed(idx, e.message ?: "Failed")) }
                    _uiState.value = UiState.Done(doneCount = 0, errorCount = uris.size)
                }
                return@launch
            }

            var doneCount = 0
            var errorCount = 0
            var totalOrig = 0L
            var totalProc = 0L
            val outputs = mutableListOf<Uri>()

            for ((seqNum, pair) in indexedUris.withIndex()) {
                val (queueIdx, uri) = pair
                ensureActive()
                _uiState.value = UiState.Progress(seqNum + 1, indexedUris.size)
                _fileEvents.emit(FileEvent.Started(queueIdx))

                try {
                    val outcome = when (_operation.value) {
                        OP_COMPRESS -> processCompress(uri)
                        OP_CONVERT  -> processConvert(uri)
                        OP_RESIZE   -> processResize(uri, seqNum + 1)
                        OP_ROTATE   -> processRotate(uri, seqNum + 1)
                        OP_ASPECT   -> processAspect(uri, seqNum + 1)
                        else        -> processCompress(uri)
                    }
                    doneCount++
                    totalOrig += outcome.originalBytes
                    totalProc += outcome.processedBytes
                    outputs.add(outcome.outputUri)
                    _fileEvents.emit(FileEvent.Success(queueIdx, outcome.outputUri, outcome.processedBytes))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    errorCount++
                    Log.e(TAG, "Batch file $queueIdx failed", e)
                    _fileEvents.emit(FileEvent.Failed(queueIdx, e.message ?: "Failed"))
                }
            }

            _uiState.value = UiState.Done(
                doneCount = doneCount,
                errorCount = errorCount,
                totalOriginalBytes = totalOrig,
                totalProcessedBytes = totalProc,
                outputUris = outputs,
                isMergedPdf = false
            )
        }
    }

    fun startBatch(uris: List<Uri>) {
        startBatchIndexed(uris.mapIndexed { idx, uri -> idx to uri })
    }

    fun cancel() {
        batchJob?.cancel()
        batchJob = null
        _uiState.value = UiState.Idle
    }

    /**
     * Bundles all processed batch output files into a single ZIP archive saved in Documents/Image Master.
     */
    suspend fun exportOutputsAsZip(outputUris: List<Uri>): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = getApplication<Application>()
            val prefix = _customPrefix.value.ifEmpty { "ImageMaster_Batch" }
            val zipName = "${prefix}_${System.currentTimeMillis()}.zip"
            val tempZip = File(ctx.cacheDir, zipName)

            val usedNames = HashSet<String>()
            ZipOutputStream(BufferedOutputStream(tempZip.outputStream())).use { zos ->
                outputUris.forEachIndexed { i, uri ->
                    val rawName = FileUtils.getFileName(ctx, uri).ifBlank { "image_${i + 1}.jpg" }
                    var entryName = rawName
                    var counter = 1
                    while (!usedNames.add(entryName)) {
                        val base = rawName.substringBeforeLast('.')
                        val ext = rawName.substringAfterLast('.', "")
                        entryName = if (ext.isNotEmpty()) "${base}_${counter}.$ext" else "${base}_$counter"
                        counter++
                    }
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        zos.putNextEntry(ZipEntry(entryName))
                        input.copyTo(zos, bufferSize = 16 * 1024)
                        zos.closeEntry()
                    }
                }
                zos.flush()
            }

            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, zipName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/Image Master")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Files.getContentUri("external")
            }
            val zipUri = ctx.contentResolver.insert(collection, cv)
                ?: throw IllegalStateException("Could not create ZIP file")

            ctx.contentResolver.openOutputStream(zipUri)?.use { out ->
                FileInputStream(tempZip).use { it.copyTo(out) }
                out.flush()
            } ?: throw IllegalStateException("Could not write ZIP file")

            tempZip.delete()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    ctx.contentResolver.update(
                        zipUri,
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                        null,
                        null
                    )
                }
            }
            zipUri
        }
    }

    // ─── Operation 1: Compress (Quality % or Target KB) ───────────────────────

    private suspend fun processCompress(uri: Uri): ItemOutcome {
        val result = if (_useTargetKb.value) {
            compressionRepo.compressByTargetKb(
                sourceUri = uri,
                targetKb = _targetKb.value,
                keepMetadata = _keepMetadata.value,
                keepOriginalFormat = _keepOriginalFormat.value
            ).getOrThrow()
        } else {
            compressionRepo.compressByQuality(
                sourceUri = uri,
                quality = _compressQuality.value,
                keepMetadata = _keepMetadata.value,
                keepOriginalFormat = _keepOriginalFormat.value
            ).getOrThrow()
        }
        return ItemOutcome(result.compressedUri, result.originalSize, result.compressedSize)
    }

    // ─── Operation 2: Convert (13 Formats + Merge PDF) ────────────────────────

    private suspend fun processConvert(uri: Uri): ItemOutcome {
        val result = conversionRepo.convert(
            sourceUri = uri,
            targetFormat = _targetFormat.value,
            quality = _convertQuality.value
        ).getOrThrow()
        return ItemOutcome(result.convertedUri, result.originalSize, result.convertedSize)
    }

    // ─── Operation 3: Resize (Percent / Max Edge / Exact W×H + 4 Formats) ─────

    private suspend fun processResize(uri: Uri, seqIndex: Int): ItemOutcome = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val origSize = FileUtils.getFileSize(context, uri)

        val bitmap = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 4096)
            ?: throw IllegalArgumentException("Could not decode bitmap: $uri")

        val resized: Bitmap = when (_resizeSubMode.value) {
            RESIZE_MODE_MAX_EDGE -> {
                val maxEdge = _resizeMaxEdge.value.coerceAtLeast(100)
                val longest = max(bitmap.width, bitmap.height)
                if (longest > maxEdge) {
                    val scale = maxEdge.toFloat() / longest.toFloat()
                    val nw = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                    val nh = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bitmap, nw, nh, true)
                    if (scaled !== bitmap) bitmap.recycle()
                    scaled
                } else {
                    bitmap
                }
            }
            RESIZE_MODE_EXACT -> {
                val tw = _resizeExactW.value.coerceIn(16, 4096)
                val th = _resizeExactH.value.coerceIn(16, 4096)
                val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                when (_resizeExactFitMode.value) {
                    FIT_PAD_WHITE, FIT_PAD_BLACK -> {
                        canvas.drawColor(if (_resizeExactFitMode.value == FIT_PAD_WHITE) Color.WHITE else Color.BLACK)
                        val fit = min(tw.toFloat() / bitmap.width, th.toFloat() / bitmap.height)
                        val dw = bitmap.width * fit
                        val dh = bitmap.height * fit
                        canvas.drawBitmap(bitmap, null, RectF((tw - dw) / 2f, (th - dh) / 2f, (tw + dw) / 2f, (th + dh) / 2f), paint)
                    }
                    else -> {
                        val srcRect = Rect()
                        AspectPreviewView.computeCropSrcRect(
                            bitmap.width, bitmap.height, tw.toFloat() / th.toFloat(),
                            AspectPreviewView.CropFocus.CENTER, srcRect
                        )
                        canvas.drawBitmap(bitmap, srcRect, Rect(0, 0, tw, th), paint)
                    }
                }
                bitmap.recycle()
                out
            }
            else -> {
                val nw = (bitmap.width * _resizePercent.value / 100f).roundToInt().coerceIn(1, 4096)
                val nh = (bitmap.height * _resizePercent.value / 100f).roundToInt().coerceIn(1, 4096)
                if (nw == bitmap.width && nh == bitmap.height) bitmap
                else {
                    val scaled = Bitmap.createScaledBitmap(bitmap, nw, nh, true)
                    if (scaled !== bitmap) bitmap.recycle()
                    scaled
                }
            }
        }

        val fmt = _exportFormat.value
        val outputName = buildBatchOutputName(context, uri, "resized", fmt, seqIndex)
        val outputUri = saveBitmapToGallery(context, resized, outputName, fmt)
        val outSize = FileUtils.getFileSize(context, outputUri)

        withContext(Dispatchers.Main) {
            runCatching {
                PaperUtils.addRecentFile(
                    RecentFile(
                        id = System.currentTimeMillis(),
                        name = outputName,
                        uri = outputUri.toString(),
                        originalSize = origSize,
                        processedSize = outSize,
                        operationType = RecentFile.OperationType.RESIZE,
                        dateProcessed = System.currentTimeMillis()
                    )
                )
                PaperUtils.incrementTotalResized()
                val saved = (origSize - outSize).coerceAtLeast(0L)
                if (saved > 0L) PaperUtils.addSavedSpace(saved)
            }.onFailure { Log.e(TAG, "persist resize failed", it) }
        }

        ItemOutcome(outputUri, origSize, outSize)
    }

    // ─── Operation 4: Rotate & Flip All (+ Universal Decode & 4 Formats) ──────

    private suspend fun processRotate(uri: Uri, seqIndex: Int): ItemOutcome = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val origSize = FileUtils.getFileSize(context, uri)

        val original = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 4096)
            ?: throw IllegalArgumentException("Could not decode bitmap: $uri")

        val matrix = Matrix().apply {
            when (_rotateAction.value) {
                ROTATE_CW_90  -> postRotate(90f)
                ROTATE_CCW_90 -> postRotate(-90f)
                ROTATE_180    -> postRotate(180f)
                FLIP_H        -> postScale(-1f, 1f)
                FLIP_V        -> postScale(1f, -1f)
            }
        }

        val transformed = Bitmap.createBitmap(
            original, 0, 0, original.width, original.height, matrix, true
        )
        if (transformed !== original) original.recycle()

        val fmt = _exportFormat.value
        val outputName = buildBatchOutputName(context, uri, "rotated", fmt, seqIndex)
        val outputUri = saveBitmapToGallery(context, transformed, outputName, fmt)
        val outSize = FileUtils.getFileSize(context, outputUri)

        withContext(Dispatchers.Main) {
            runCatching {
                PaperUtils.addRecentFile(
                    RecentFile(
                        id = System.currentTimeMillis(),
                        name = outputName,
                        uri = outputUri.toString(),
                        originalSize = origSize,
                        processedSize = outSize,
                        operationType = RecentFile.OperationType.ROTATE,
                        dateProcessed = System.currentTimeMillis()
                    )
                )
                PaperUtils.incrementTotalCompressed()
            }.onFailure { Log.e(TAG, "persist rotate failed", it) }
        }

        ItemOutcome(outputUri, origSize, outSize)
    }

    // ─── Operation 5: Batch Aspect Ratio (NEW 5th Batch Mode!) ────────────────

    private suspend fun processAspect(uri: Uri, seqIndex: Int): ItemOutcome = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val origSize = FileUtils.getFileSize(context, uri)

        val original = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 4096)
            ?: throw IllegalArgumentException("Could not decode bitmap: $uri")

        val ratioW = _aspectW.value
        val ratioH = _aspectH.value
        val style = _aspectFillStyle.value
        val cropToFill = style == ASPECT_FILL_CROP
        val targetRatio = (ratioW / ratioH).coerceIn(0.2f, 5f)
        val (outW, outH) = AspectPreviewView.computeOutputDimensions(
            original.width, original.height, ratioW, ratioH, cropToFill
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        if (cropToFill) {
            val srcRect = Rect()
            AspectPreviewView.computeCropSrcRect(
                original.width, original.height, targetRatio,
                AspectPreviewView.CropFocus.CENTER, srcRect
            )
            canvas.drawBitmap(original, srcRect, Rect(0, 0, outW, outH), paint)
        } else {
            when (style) {
                ASPECT_FILL_BLUR -> {
                    val blurred = createFastBlur(original)
                    val blurSrc = Rect()
                    AspectPreviewView.computeCropSrcRect(
                        blurred.width, blurred.height, targetRatio,
                        AspectPreviewView.CropFocus.CENTER, blurSrc
                    )
                    canvas.drawBitmap(blurred, blurSrc, Rect(0, 0, outW, outH), paint)
                    blurred.recycle()
                    canvas.drawColor(0x38000000)
                }
                ASPECT_FILL_WHITE -> canvas.drawColor(Color.WHITE)
                ASPECT_FILL_BLACK -> canvas.drawColor(Color.BLACK)
                else -> canvas.drawColor(extractAmbientColor(original))
            }
            val fit = min(outW.toFloat() / original.width, outH.toFloat() / original.height)
            val dw = original.width * fit
            val dh = original.height * fit
            canvas.drawBitmap(original, null, RectF((outW - dw) / 2f, (outH - dh) / 2f, (outW + dw) / 2f, (outH + dh) / 2f), paint)
        }
        original.recycle()

        val fmt = _exportFormat.value
        val outputName = buildBatchOutputName(context, uri, "aspect", fmt, seqIndex)
        val outputUri = saveBitmapToGallery(context, output, outputName, fmt)
        val outSize = FileUtils.getFileSize(context, outputUri)

        withContext(Dispatchers.Main) {
            runCatching {
                PaperUtils.addRecentFile(
                    RecentFile(
                        id = System.currentTimeMillis(),
                        name = outputName,
                        uri = outputUri.toString(),
                        originalSize = origSize,
                        processedSize = outSize,
                        operationType = RecentFile.OperationType.ASPECT,
                        dateProcessed = System.currentTimeMillis()
                    )
                )
                PaperUtils.incrementTotalCompressed()
            }.onFailure { Log.e(TAG, "persist aspect failed", it) }
        }

        ItemOutcome(outputUri, origSize, outSize)
    }

    private fun buildBatchOutputName(
        context: Application,
        sourceUri: Uri,
        suffix: String,
        format: String,
        seqIndex: Int
    ): String {
        val ext = when (format.uppercase()) {
            "PNG" -> "png"
            "WEBP" -> "webp"
            "AVIF" -> "avif"
            else -> "jpg"
        }
        val prefix = _customPrefix.value
        return if (prefix.isNotEmpty()) {
            "${prefix}_${String.format("%03d", seqIndex)}_${System.currentTimeMillis() % 10000}.$ext"
        } else {
            val originalName = FileUtils.getFileName(context, sourceUri)
            FileUtils.generateOutputFileName(originalName, suffix, ext)
        }
    }

    private fun saveBitmapToGallery(
        context: Application,
        bmp: Bitmap,
        outputName: String,
        format: String
    ): Uri {
        val fmt = format.trim().uppercase()
        val quality = PaperUtils.getSettings().compressionQuality.coerceIn(75, 100)
        val mime = when (fmt) {
            "PNG" -> "image/png"
            "WEBP" -> "image/webp"
            "AVIF" -> "image/avif"
            else -> "image/jpeg"
        }

        val tempFile = File(context.cacheDir, outputName)
        try {
            tempFile.outputStream().use { out ->
                when (fmt) {
                    "PNG" -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    "WEBP" -> {
                        val webpFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                            Bitmap.CompressFormat.WEBP_LOSSY
                        else
                            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                        bmp.compress(webpFmt, quality, out)
                    }
                    "AVIF" -> AvifWriter.write(bmp, out, quality = quality.coerceAtMost(95))
                    else -> bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
                }
                out.flush()
            }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }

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
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null
                )
            }
        }
        return outputUri
    }

    private fun insertOutputFile(context: Application, outputName: String, mime: String): Uri? {
        val resolver = context.contentResolver
        val picturesCv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, outputName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Image Master")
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
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/Image Master")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            return runCatching {
                resolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), filesCv)
            }.getOrNull()
        }
        return null
    }

    private fun createFastBlur(source: Bitmap): Bitmap {
        val scale = min(160f / source.width, 160f / source.height).coerceAtMost(1f)
        val w = (source.width * scale).toInt().coerceAtLeast(16)
        val h = (source.height * scale).toInt().coerceAtLeast(16)
        val small = source.scale(w, h, filter = true)
        val work = if (small.config == Bitmap.Config.ARGB_8888 && small.isMutable) small
        else {
            val copy = small.copy(Bitmap.Config.ARGB_8888, true)
            if (small !== source) small.recycle()
            copy
        }
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        val r = 8.coerceIn(1, min(w, h) / 3)
        val div = r * 2 + 1
        repeat(3) {
            for (y in 0 until h) {
                var rs = 0; var gs = 0; var bs = 0; val row = y * w
                for (i in -r..r) { val c = pixels[row + i.coerceIn(0, w - 1)]; rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF }
                for (x in 0 until w) {
                    temp[row + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val cO = pixels[row + (x - r).coerceIn(0, w - 1)]; val cI = pixels[row + (x + r + 1).coerceIn(0, w - 1)]
                    rs += ((cI shr 16) and 0xFF) - ((cO shr 16) and 0xFF)
                    gs += ((cI shr 8) and 0xFF) - ((cO shr 8) and 0xFF)
                    bs += (cI and 0xFF) - (cO and 0xFF)
                }
            }
            for (x in 0 until w) {
                var rs = 0; var gs = 0; var bs = 0
                for (i in -r..r) { val c = temp[i.coerceIn(0, h - 1) * w + x]; rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF }
                for (y in 0 until h) {
                    pixels[y * w + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val cO = temp[(y - r).coerceIn(0, h - 1) * w + x]; val cI = temp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    rs += ((cI shr 16) and 0xFF) - ((cO shr 16) and 0xFF)
                    gs += ((cI shr 8) and 0xFF) - ((cO shr 8) and 0xFF)
                    bs += (cI and 0xFF) - (cO and 0xFF)
                }
            }
        }
        work.setPixels(pixels, 0, w, 0, 0, w, h)
        return work
    }

    private fun extractAmbientColor(bitmap: Bitmap): Int {
        val sample = bitmap.scale(24, 24, filter = true)
        var r = 0L; var g = 0L; var b = 0L; var count = 0L
        for (y in 0 until 24) {
            for (x in 0 until 24) {
                if (x <= 2 || x >= 21 || y <= 2 || y >= 21) {
                    val c = sample.getPixel(x, y)
                    if (Color.alpha(c) > 64) {
                        r += Color.red(c); g += Color.green(c); b += Color.blue(c); count++
                    }
                }
            }
        }
        if (sample !== bitmap) sample.recycle()
        if (count == 0L) return Color.parseColor("#1E293B")
        return Color.rgb((r / count).toInt().coerceIn(0, 255), (g / count).toInt().coerceIn(0, 255), (b / count).toInt().coerceIn(0, 255))
    }

    override fun onCleared() {
        super.onCleared()
        batchJob?.cancel()
    }
}
