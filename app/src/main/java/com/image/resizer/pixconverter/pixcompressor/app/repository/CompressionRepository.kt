package com.image.resizer.pixconverter.pixcompressor.app.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.image.resizer.pixconverter.pixcompressor.app.models.CompressionResult
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageCompressor
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CompressionRepository(private val context: Context) {

    companion object {
        private const val TAG = "CompressionRepository"
    }

    suspend fun compressByQuality(
        sourceUri: Uri, quality: Int, keepMetadata: Boolean = true,
        keepOriginalFormat: Boolean = false, onProgress: (Int) -> Unit = {}
    ): Result<CompressionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val result = ImageCompressor.compressByQuality(
                context = context, sourceUri = sourceUri,
                quality = quality.coerceIn(1, 100), keepMetadata = keepMetadata,
                keepOriginalFormat = keepOriginalFormat, onProgress = onProgress
            )
            persistResult(result)
            result
        }.onFailure {
            Log.e(TAG, "compressByQuality failed", it)
        }
    }

    suspend fun compressByTargetKb(
        sourceUri: Uri, targetKb: Int, keepMetadata: Boolean = true,
        keepOriginalFormat: Boolean = false, onProgress: (Int) -> Unit = {}
    ): Result<CompressionResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(targetKb > 0) { "targetKb must be > 0" }
            val result = ImageCompressor.compressByTargetKb(
                context = context,
                sourceUri = sourceUri,
                targetKb = targetKb,
                keepMetadata = keepMetadata,
                keepOriginalFormat = keepOriginalFormat,
                onProgress = onProgress
            )
            persistResult(result)
            result
        }.onFailure {
            Log.e(TAG, "compressByTargetKb failed", it)
        }
    }

    suspend fun compress(
        sourceUri: Uri, quality: Int, keepMetadata: Boolean = true,
        keepOriginalFormat: Boolean = false, onProgress: (Int) -> Unit = {}
    ): Result<CompressionResult> = compressByQuality(
        sourceUri = sourceUri,
        quality = quality,
        keepMetadata = keepMetadata,
        keepOriginalFormat = keepOriginalFormat,
        onProgress = onProgress
    )

    private suspend fun persistResult(result: CompressionResult) {
        withContext(Dispatchers.Main) {
            try {
                val recentFile = RecentFile(
                    id = System.currentTimeMillis(),
                    name = result.fileName,
                    uri = result.compressedUri.toString(),
                    originalSize = result.originalSize,
                    processedSize = result.compressedSize,
                    operationType = RecentFile.OperationType.COMPRESS,
                    dateProcessed = System.currentTimeMillis()
                )
                PaperUtils.addRecentFile(recentFile)
                PaperUtils.incrementTotalCompressed()
                PaperUtils.addSavedSpace(result.savedBytes)
            } catch (e: Exception) {
                Log.e(TAG, "persistResult failed — compression still succeeded", e)
            }
        }
    }
}