package com.image.resizer.pixconverter.pixcompressor.app.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.models.ConversionResult
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageConverter
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ConversionRepository(private val context: Context) {

    companion object {
        private const val TAG = "ConversionRepository"
    }

    suspend fun convert(
        sourceUri: Uri,
        targetFormat: String,
        quality: Int = AppConstants.QUALITY_HIGH,
        width: Int? = null,
        height: Int? = null,
        onProgress: (Int) -> Unit = {}
    ): Result<ConversionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val result = ImageConverter.convert(
                context = context,
                sourceUri = sourceUri,
                targetFormat = targetFormat.trim().uppercase(),
                quality = quality.coerceIn(1, 100),
                targetWidth = width,
                targetHeight = height,
                onProgress = onProgress
            )
            persistResult(result)
            result
        }.onFailure {
            Log.e(TAG, "convert failed [format=$targetFormat]", it)
        }
    }

    suspend fun convertImagesToPdf(
        sourceUris: List<Uri>,
        outputFileName: String = "merged_${System.currentTimeMillis()}",
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceUris.isNotEmpty()) { "No images provided for PDF merge" }
            val outputUri = ImageConverter.convertImagesToPdf(
                context = context,
                sourceUris = sourceUris,
                outputFileName = outputFileName,
                onProgress = onProgress
            )
            persistPdfResult(outputUri)
            outputUri
        }.onFailure {
            Log.e(TAG, "convertImagesToPdf failed [count=${sourceUris.size}]", it)
        }
    }

    suspend fun convertPdfToImages(
        pdfUri: Uri,
        quality: Int = AppConstants.QUALITY_HIGH,
        targetFormat: String = AppConstants.FORMAT_JPG,
        onPageProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<List<Uri>> = withContext(Dispatchers.IO) {
        runCatching {
            val uris = ImageConverter.convertPdfToImages(
                context = context,
                pdfUri = pdfUri,
                quality = quality.coerceIn(1, 100),
                targetFormat = targetFormat,
                onProgress = onPageProgress
            )
            uris.forEach { persistPdfResult(it) }
            uris
        }.onFailure {
            Log.e(TAG, "convertPdfToImages failed", it)
        }
    }

    private suspend fun persistResult(result: ConversionResult) {
        withContext(Dispatchers.Main) {
            runCatching {
                PaperUtils.addRecentFile(
                    RecentFile(
                        name = result.fileName,
                        uri = result.convertedUri.toString(),
                        originalSize = result.originalSize,
                        processedSize = result.convertedSize,
                        operationType = RecentFile.OperationType.CONVERT
                    )
                )
                PaperUtils.incrementTotalConverted()
            }.onFailure {
                Log.e(TAG, "persistResult failed — conversion still succeeded", it)
            }
        }
    }

    private suspend fun persistPdfResult(outputUri: Uri) {
        withContext(Dispatchers.Main) {
            runCatching {
                val size = FileUtils.getFileSize(context, outputUri)
                val name = FileUtils.getFileName(context, outputUri)
                PaperUtils.addRecentFile(
                    RecentFile(
                        name = name,
                        uri = outputUri.toString(),
                        originalSize = size,
                        processedSize = size,
                        operationType = RecentFile.OperationType.CONVERT
                    )
                )
                PaperUtils.incrementTotalConverted()
            }.onFailure {
                Log.e(TAG, "persistPdfResult failed", it)
            }
        }
    }
}