package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.graphics.scale
import com.image.resizer.pixconverter.pixcompressor.app.models.ResizeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object ImageResizer {
    data class ResolutionPreset(
        val label: String,
        val width: Int,
        val height: Int
    )

    fun generatePresets(originalWidth: Int, originalHeight: Int): List<ResolutionPreset> {
        if (originalWidth <= 0 || originalHeight <= 0) return emptyList()

        val isLandscape = originalWidth >= originalHeight
        val longEdge = if (isLandscape) originalWidth else originalHeight
        val shortEdge = if (isLandscape) originalHeight else originalWidth
        val ratio = shortEdge.toFloat() / longEdge.toFloat()

        val targets = listOf(480, 720, 1080, 1440, 2160)

        return targets
            .filter { it < longEdge }
            .map { target ->
                val other = (target * ratio).toInt().coerceAtLeast(1)
                val w = if (isLandscape) target else other
                val h = if (isLandscape) other else target
                val label = when (target) {
                    480 -> "480p"
                    720 -> "720p (HD)"
                    1080 -> "1080p (FHD)"
                    1440 -> "1440p (QHD)"
                    2160 -> "2160p (4K)"
                    else -> "${target}p"
                }
                ResolutionPreset(label = label, width = w, height = h)
            }
    }

    suspend fun resize(
        context: Context, sourceUri: Uri, targetWidth: Int, targetHeight: Int,
        maintainAspect: Boolean = true, quality: Int = 90, onProgress: (Int) -> Unit = {}
    ): ResizeResult = withContext(Dispatchers.IO) {

        val startTime = System.currentTimeMillis()
        onProgress(10)

        val original = BitmapUtils.decodeSampledBitmap(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode bitmap")
        ensureActive()
        onProgress(30)

        val originalW = original.width
        val originalH = original.height
        val originalSize = FileUtils.getFileSize(context, sourceUri)
        val originalName = FileUtils.getFileName(context, sourceUri)

        val (finalW, finalH) = if (maintainAspect) {
            computeAspectDimensions(originalW, originalH, targetWidth, targetHeight)
        } else {
            targetWidth to targetHeight
        }

        val resized = original.scale(finalW, finalH)
        original.recycle()
        ensureActive()
        onProgress(60)

        val outputName = FileUtils.generateOutputFileName(originalName, "resized", "jpg")
        // Write to cache first — avoids FileNotFoundException on IS_PENDING MediaStore URIs
        val tempFile = java.io.File(context.cacheDir, outputName)
        tempFile.outputStream().use { out ->
            resized.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
            out.flush()
        }
        resized.recycle()
        ensureActive()
        onProgress(75)

        val outputUri = copyTempToMediaStore(context, tempFile, outputName)
            ?: throw IllegalStateException("Could not save resized image to storage")
        tempFile.delete()

        ExifCopier.copyExif(context, sourceUri, outputUri)
        onProgress(100)

        val resizedSize = FileUtils.getFileSize(context, outputUri)

        ResizeResult(
            originalUri = sourceUri,
            resizedUri = outputUri,
            originalWidth = originalW,
            originalHeight = originalH,
            newWidth = finalW,
            newHeight = finalH,
            originalSize = originalSize,
            resizedSize = resizedSize,
            fileName = outputName,
            durationMs = System.currentTimeMillis() - startTime
        )
    }

    suspend fun resizeByPercent(
        context: Context, sourceUri: Uri, percent: Int,
        quality: Int = 90, onProgress: (Int) -> Unit = {}
    ): ResizeResult = withContext(Dispatchers.IO) {

        val startTime = System.currentTimeMillis()
        onProgress(10)

        val original = BitmapUtils.decodeSampledBitmap(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode bitmap")
        ensureActive()
        onProgress(30)

        val originalW = original.width
        val originalH = original.height
        val originalSize = FileUtils.getFileSize(context, sourceUri)
        val originalName = FileUtils.getFileName(context, sourceUri)

        val factor = percent / 100f
        val finalW = (originalW * factor).toInt().coerceAtLeast(1)
        val finalH = (originalH * factor).toInt().coerceAtLeast(1)

        val resized = original.scale(finalW, finalH)
        original.recycle()
        ensureActive()
        onProgress(60)

        val outputName = FileUtils.generateOutputFileName(originalName, "resized", "jpg")
        val tempFile = java.io.File(context.cacheDir, outputName)
        tempFile.outputStream().use { out ->
            resized.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
            out.flush()
        }
        resized.recycle()
        ensureActive()
        onProgress(75)

        val outputUri = copyTempToMediaStore(context, tempFile, outputName)
            ?: throw IllegalStateException("Could not save resized image to storage")
        tempFile.delete()

        ExifCopier.copyExif(context, sourceUri, outputUri)
        onProgress(100)

        val resizedSize = FileUtils.getFileSize(context, outputUri)

        ResizeResult(
            originalUri = sourceUri,
            resizedUri = outputUri,
            originalWidth = originalW,
            originalHeight = originalH,
            newWidth = finalW,
            newHeight = finalH,
            originalSize = originalSize,
            resizedSize = resizedSize,
            fileName = outputName,
            durationMs = System.currentTimeMillis() - startTime
        )
    }

    private fun computeAspectDimensions(
        origW: Int,
        origH: Int,
        targetW: Int,
        targetH: Int
    ): Pair<Int, Int> {
        val scaleW = targetW.toFloat() / origW
        val scaleH = targetH.toFloat() / origH
        val scale = minOf(scaleW, scaleH)
        val w = (origW * scale).toInt().coerceAtLeast(1)
        val h = (origH * scale).toInt().coerceAtLeast(1)
        return w to h
    }

    private fun copyTempToMediaStore(
        context: Context,
        tempFile: java.io.File,
        name: String
    ): android.net.Uri? {
        return try {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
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
                    android.provider.MediaStore.Images.Media.getContentUri(
                        android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
                    )
                else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI

            val uri = context.contentResolver.insert(collection, cv) ?: return null

            context.contentResolver.openOutputStream(uri)?.use { out ->
                java.io.FileInputStream(tempFile).use { it.copyTo(out) }
                out.flush()
            }

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                context.contentResolver.update(
                    uri,
                    android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                    }, null, null
                )
            }
            uri
        } catch (e: Exception) {
            android.util.Log.e("ImageResizer", "copyTempToMediaStore failed", e)
            null
        }
    }
}