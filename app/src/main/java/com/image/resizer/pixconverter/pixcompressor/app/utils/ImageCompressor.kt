package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Log
import com.image.resizer.pixconverter.pixcompressor.app.models.CompressionResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.ExifCopier.copyExifToFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.ExifCopier.copyTempToMediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

object ImageCompressor {
    private const val TAG = "ImageCompressor"

    suspend fun compressByQuality(
        context: Context,
        sourceUri: Uri,
        quality: Int,
        keepMetadata: Boolean = true,
        keepOriginalFormat: Boolean = false,
        outputUri: Uri? = null,
        onProgress: (Int) -> Unit = {}
    ): CompressionResult = withContext(Dispatchers.IO) {

        val startTime    = System.currentTimeMillis()
        val originalSize = FileUtils.getFileSize(context, sourceUri)
        val originalName = FileUtils.getFileName(context, sourceUri)
        val outputName   = FileUtils.generateOutputFileName(originalName, "compressed", "jpg")

        onProgress(10)

        val bitmap = BitmapUtils.decodeSampledBitmap(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode bitmap from URI")

        ensureActive()
        onProgress(40)

        val width  = bitmap.width
        val height = bitmap.height

        val bos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), bos)
        bitmap.recycle()
        val compressedBytes = bos.toByteArray()

        ensureActive()
        onProgress(70)

        // Step 1 — write bytes to cache dir
        val tempFile = File(context.cacheDir, outputName)
        tempFile.writeBytes(compressedBytes)

        // Step 2 — copy EXIF to temp file before moving to MediaStore
        if (keepMetadata) {
            runCatching { copyExifToFile(context, sourceUri, tempFile) }
                .onFailure { Log.w(TAG, "EXIF copy failed — continuing", it) }
        }

        onProgress(85)

        // Step 3 — copy temp file to MediaStore
        val savedUri = outputUri
            ?: copyTempToMediaStore(context, tempFile, outputName)
            ?: throw IllegalStateException("Could not save compressed image to storage")

        // If outputUri provided by caller — write bytes to it directly
        if (outputUri != null) {
            context.contentResolver.openOutputStream(outputUri)?.use { out ->
                FileInputStream(tempFile).use { it.copyTo(out) }
                out.flush()
            }
        }

        tempFile.delete()
        onProgress(100)

        CompressionResult(
            originalUri    = sourceUri,
            compressedUri  = savedUri,
            originalSize   = originalSize,
            compressedSize = compressedBytes.size.toLong(),
            quality        = quality,
            width          = width,
            height         = height,
            fileName       = outputName,
            durationMs     = System.currentTimeMillis() - startTime
        )
    }

    // ─── Compress by target KB ────────────────────────────────────────────────

    suspend fun compressByTargetKb(
        context: Context,
        sourceUri: Uri,
        targetKb: Int,
        keepMetadata: Boolean = true,
        keepOriginalFormat: Boolean = false,
        onProgress: (Int) -> Unit = {}
    ): CompressionResult = withContext(Dispatchers.IO) {

        val startTime    = System.currentTimeMillis()
        val targetBytes  = targetKb * 1024L
        val originalSize = FileUtils.getFileSize(context, sourceUri)
        val originalName = FileUtils.getFileName(context, sourceUri)
        val outputName   = FileUtils.generateOutputFileName(originalName, "compressed", "jpg")

        onProgress(10)

        val bitmap = BitmapUtils.decodeSampledBitmap(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode bitmap")

        val width  = bitmap.width
        val height = bitmap.height
        onProgress(30)

        // Binary search for best quality under target size
        var low = 1; var high = 100
        var bestBytes   = ByteArray(0)
        var bestQuality = high

        while (low <= high) {
            ensureActive()
            val mid = (low + high) / 2
            val bos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, mid, bos)
            val bytes = bos.toByteArray()
            if (bytes.size <= targetBytes) {
                bestBytes = bytes; bestQuality = mid; low = mid + 1
            } else {
                high = mid - 1
            }
            onProgress(30 + (55 * (100 - (high - low).coerceAtLeast(0)) / 100))
        }

        // Fallback — use quality=1 if nothing fits
        if (bestBytes.isEmpty()) {
            val bos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 1, bos)
            bestBytes = bos.toByteArray(); bestQuality = 1
        }
        bitmap.recycle()
        ensureActive()
        onProgress(85)

        // Step 1 — write to cache dir
        val tempFile = File(context.cacheDir, outputName)
        tempFile.writeBytes(bestBytes)

        // Step 2 — copy EXIF to temp file
        if (keepMetadata) {
            runCatching { ExifCopier.copyExifToFile(context, sourceUri, tempFile) }
                .onFailure { Log.w(TAG, "EXIF copy failed — continuing", it) }
        }

        // Step 3 — copy to MediaStore
        val savedUri = ExifCopier.copyTempToMediaStore(context, tempFile, outputName)
            ?: throw IllegalStateException("Could not save compressed image to storage")

        tempFile.delete()
        onProgress(100)

        CompressionResult(
            originalUri    = sourceUri,
            compressedUri  = savedUri,
            originalSize   = originalSize,
            compressedSize = bestBytes.size.toLong(),
            quality        = bestQuality,
            width          = width,
            height         = height,
            fileName       = outputName,
            durationMs     = System.currentTimeMillis() - startTime
        )
    }


    @Suppress("DEPRECATION")
    private fun getCompressFormat(mimeType: String): Bitmap.CompressFormat {
        return when (mimeType.lowercase()) {
            "image/png" -> Bitmap.CompressFormat.PNG
            "image/webp" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
            }
            else -> Bitmap.CompressFormat.JPEG
        }
    }

    private fun getExtensionFromMimeType(mimeType: String): String {
        return when (mimeType.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
    }
}
