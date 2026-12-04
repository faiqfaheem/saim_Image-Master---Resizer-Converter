package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.graphics.scale
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.models.ResizeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt

object ImageResizer {

    private const val TAG = "ImageResizer"

    enum class FitMode {
        CROP_FILL,
        PAD_WHITE,
        PAD_BLACK,
        STRETCH
    }

    enum class PresetGroup {
        RESOLUTION,
        SOCIAL,
        DOCUMENT
    }

    data class ResolutionPreset(
        val label: String,
        val width: Int,
        val height: Int,
        val group: PresetGroup = PresetGroup.RESOLUTION,
        val locksAspect: Boolean = true
    )

    fun generatePresets(originalWidth: Int, originalHeight: Int): List<ResolutionPreset> {
        if (originalWidth <= 0 || originalHeight <= 0) return socialAndDocumentPresets()

        val isLandscape = originalWidth >= originalHeight
        val longEdge = if (isLandscape) originalWidth else originalHeight
        val shortEdge = if (isLandscape) originalHeight else originalWidth
        val ratio = shortEdge.toFloat() / longEdge.toFloat()

        val targets = listOf(480, 720, 1080, 1440, 2160)
        val resPresets = targets
            .filter { it != longEdge && (it < longEdge || longEdge < 720 && it <= 1080) }
            .map { target ->
                val other = (target * ratio).roundToInt().coerceAtLeast(1)
                val w = if (isLandscape) target else other
                val h = if (isLandscape) other else target
                val label = when (target) {
                    480 -> "480p"
                    720 -> "720p HD"
                    1080 -> "1080p FHD"
                    1440 -> "1440p QHD"
                    2160 -> "4K UHD"
                    else -> "${target}p"
                }
                ResolutionPreset(label = label, width = w, height = h, group = PresetGroup.RESOLUTION, locksAspect = true)
            }

        return resPresets + socialAndDocumentPresets()
    }

    fun socialAndDocumentPresets(): List<ResolutionPreset> = listOf(
        ResolutionPreset("IG Square", 1080, 1080, PresetGroup.SOCIAL, locksAspect = false),
        ResolutionPreset("IG Portrait", 1080, 1350, PresetGroup.SOCIAL, locksAspect = false),
        ResolutionPreset("Story / Reels", 1080, 1920, PresetGroup.SOCIAL, locksAspect = false),
        ResolutionPreset("YT Thumb", 1280, 720, PresetGroup.SOCIAL, locksAspect = false),
        ResolutionPreset("LinkedIn", 1200, 627, PresetGroup.SOCIAL, locksAspect = false),
        ResolutionPreset("X Header", 1500, 500, PresetGroup.SOCIAL, locksAspect = false),
        ResolutionPreset("Passport 2×2\"", 600, 600, PresetGroup.DOCUMENT, locksAspect = false),
        ResolutionPreset("Visa 35×45mm", 413, 531, PresetGroup.DOCUMENT, locksAspect = false),
        ResolutionPreset("4×6\" Print", 1200, 1800, PresetGroup.DOCUMENT, locksAspect = false),
        ResolutionPreset("A4 150 DPI", 1240, 1754, PresetGroup.DOCUMENT, locksAspect = false)
    )

    suspend fun resize(
        context: Context,
        sourceUri: Uri,
        targetWidth: Int,
        targetHeight: Int,
        maintainAspect: Boolean = true,
        quality: Int = 90,
        outputFormat: String = AppConstants.FORMAT_JPG,
        fitMode: FitMode = FitMode.CROP_FILL,
        maxFileSizeKb: Int? = null,
        cropBiasX: Float = 0.5f,
        cropBiasY: Float = 0.5f,
        onProgress: (Int) -> Unit = {}
    ): ResizeResult = withContext(Dispatchers.IO) {

        val startTime = System.currentTimeMillis()
        onProgress(10)

        val original = UniversalImageDecoder.decodeUri(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode image")
        ensureActive()
        onProgress(30)

        val originalW = original.width
        val originalH = original.height
        val originalSize = FileUtils.getFileSize(context, sourceUri)
        val originalName = FileUtils.getFileName(context, sourceUri)

        val safeW = targetWidth.coerceIn(1, AppConstants.MAX_IMAGE_DIMENSION)
        val safeH = targetHeight.coerceIn(1, AppConstants.MAX_IMAGE_DIMENSION)

        val resized: Bitmap = if (maintainAspect) {
            val (finalW, finalH) = computeAspectDimensions(originalW, originalH, safeW, safeH)
            original.scale(finalW, finalH)
        } else {
            renderWithFitMode(original, safeW, safeH, fitMode, cropBiasX, cropBiasY)
        }

        val finalW = resized.width
        val finalH = resized.height
        if (resized !== original) original.recycle()
        ensureActive()
        onProgress(60)

        val fmt = outputFormat.trim().uppercase().takeIf {
            it in setOf("JPG", "PNG", "WEBP", "AVIF")
        } ?: "JPG"
        val ext = AppConstants.formatToExtension(fmt)
        val mime = AppConstants.formatToMimeType(fmt)
        val outputName = FileUtils.generateOutputFileName(originalName, "resized", ext)
        val tempFile = File(context.cacheDir, outputName)

        try {
            encodeBitmapToFile(
                bitmap = resized,
                outFile = tempFile,
                format = fmt,
                quality = quality.coerceIn(1, 100),
                maxFileSizeKb = maxFileSizeKb?.takeIf { it >= 10 }
            )
        } finally {
            resized.recycle()
        }

        ensureActive()
        onProgress(80)

        val outputUri = copyTempToMediaStore(context, tempFile, outputName, mime)
            ?: throw IllegalStateException("Could not save resized image to storage")
        tempFile.delete()

        if (fmt == "JPG") {
            runCatching { ExifCopier.copyExif(context, sourceUri, outputUri) }
        }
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
        context: Context,
        sourceUri: Uri,
        percent: Int,
        quality: Int = 90,
        outputFormat: String = AppConstants.FORMAT_JPG,
        maxFileSizeKb: Int? = null,
        onProgress: (Int) -> Unit = {}
    ): ResizeResult = withContext(Dispatchers.IO) {

        val startTime = System.currentTimeMillis()
        onProgress(10)

        val original = UniversalImageDecoder.decodeUri(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode image")
        ensureActive()
        onProgress(30)

        val originalW = original.width
        val originalH = original.height
        val originalSize = FileUtils.getFileSize(context, sourceUri)
        val originalName = FileUtils.getFileName(context, sourceUri)

        val factor = percent.coerceIn(5, 300) / 100f
        val finalW = (originalW * factor).roundToInt().coerceIn(1, AppConstants.MAX_IMAGE_DIMENSION)
        val finalH = (originalH * factor).roundToInt().coerceIn(1, AppConstants.MAX_IMAGE_DIMENSION)

        val resized = original.scale(finalW, finalH)
        if (resized !== original) original.recycle()
        ensureActive()
        onProgress(60)

        val fmt = outputFormat.trim().uppercase().takeIf {
            it in setOf("JPG", "PNG", "WEBP", "AVIF")
        } ?: "JPG"
        val ext = AppConstants.formatToExtension(fmt)
        val mime = AppConstants.formatToMimeType(fmt)
        val outputName = FileUtils.generateOutputFileName(originalName, "resized", ext)
        val tempFile = File(context.cacheDir, outputName)

        try {
            encodeBitmapToFile(
                bitmap = resized,
                outFile = tempFile,
                format = fmt,
                quality = quality.coerceIn(1, 100),
                maxFileSizeKb = maxFileSizeKb?.takeIf { it >= 10 }
            )
        } finally {
            resized.recycle()
        }

        ensureActive()
        onProgress(80)

        val outputUri = copyTempToMediaStore(context, tempFile, outputName, mime)
            ?: throw IllegalStateException("Could not save resized image to storage")
        tempFile.delete()

        if (fmt == "JPG") {
            runCatching { ExifCopier.copyExif(context, sourceUri, outputUri) }
        }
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

    private fun renderWithFitMode(
        src: Bitmap,
        targetW: Int,
        targetH: Int,
        fitMode: FitMode,
        cropBiasX: Float = 0.5f,
        cropBiasY: Float = 0.5f
    ): Bitmap {
        return when (fitMode) {
            FitMode.STRETCH -> src.scale(targetW, targetH)
            FitMode.CROP_FILL -> {
                val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val srcRatio = src.width.toFloat() / src.height.toFloat()
                val dstRatio = targetW.toFloat() / targetH.toFloat()
                val srcRect = if (srcRatio > dstRatio) {
                    val cropW = (src.height * dstRatio).roundToInt().coerceIn(1, src.width)
                    val maxLeft = (src.width - cropW).coerceAtLeast(0)
                    val left = (maxLeft * cropBiasX.coerceIn(0f, 1f)).roundToInt().coerceIn(0, maxLeft)
                    Rect(left, 0, left + cropW, src.height)
                } else {
                    val cropH = (src.width / dstRatio).roundToInt().coerceIn(1, src.height)
                    val maxTop = (src.height - cropH).coerceAtLeast(0)
                    val top = (maxTop * cropBiasY.coerceIn(0f, 1f)).roundToInt().coerceIn(0, maxTop)
                    Rect(0, top, src.width, top + cropH)
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(src, srcRect, Rect(0, 0, targetW, targetH), paint)
                out
            }
            FitMode.PAD_WHITE, FitMode.PAD_BLACK -> {
                val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                canvas.drawColor(if (fitMode == FitMode.PAD_WHITE) Color.WHITE else Color.BLACK)
                val (fitW, fitH) = computeAspectDimensions(src.width, src.height, targetW, targetH)
                val left = (targetW - fitW) / 2
                val top = (targetH - fitH) / 2
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(
                    src,
                    Rect(0, 0, src.width, src.height),
                    Rect(left, top, left + fitW, top + fitH),
                    paint
                )
                out
            }
        }
    }

    private fun encodeBitmapToFile(
        bitmap: Bitmap,
        outFile: File,
        format: String,
        quality: Int,
        maxFileSizeKb: Int?
    ) {
        fun writeOnce(q: Int) {
            outFile.outputStream().use { out ->
                when (format) {
                    "AVIF" -> AvifWriter.write(bitmap, out, q)
                    "PNG" -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    "WEBP" -> {
                        val wf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            if (q >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS
                            else Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                        }
                        bitmap.compress(wf, q, out)
                    }
                    else -> bitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
                }
                out.flush()
            }
        }

        writeOnce(quality)

        // Optional Max KB cap for lossy formats (binary search quality to hit target under KB cap)
        if (maxFileSizeKb != null && format != "PNG") {
            val maxBytes = maxFileSizeKb.toLong() * 1024L
            if (outFile.length() > maxBytes) {
                var lo = 8
                var hi = quality.coerceAtLeast(10)
                var bestQ = lo
                var iterations = 0
                while (lo <= hi && iterations < 6) {
                    val mid = (lo + hi) / 2
                    writeOnce(mid)
                    if (outFile.length() <= maxBytes) {
                        bestQ = mid
                        lo = mid + 1
                    } else {
                        hi = mid - 1
                    }
                    iterations++
                }
                writeOnce(bestQ)
            }
        }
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
        val w = (origW * scale).roundToInt().coerceAtLeast(1)
        val h = (origH * scale).roundToInt().coerceAtLeast(1)
        return w to h
    }

    private fun copyTempToMediaStore(
        context: Context,
        tempFile: File,
        name: String,
        mimeType: String
    ): Uri? {
        // Primary: Pictures/Image Master via Images collection
        insertMediaStore(context, tempFile, name, mimeType, useFiles = false)?.let { return it }
        // Fallback (e.g. AVIF on older Android): Documents/Image Master via Files collection
        return insertMediaStore(context, tempFile, name, mimeType, useFiles = true)
    }

    private fun insertMediaStore(
        context: Context,
        tempFile: File,
        name: String,
        mimeType: String,
        useFiles: Boolean
    ): Uri? {
        return try {
            val folder = if (useFiles) Environment.DIRECTORY_DOCUMENTS else Environment.DIRECTORY_PICTURES
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/${AppConstants.DEFAULT_OUTPUT_FOLDER}")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val collection = if (useFiles) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else MediaStore.Files.getContentUri("external")
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val uri = context.contentResolver.insert(collection, cv) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tempFile).use { it.copyTo(out) }
                out.flush()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null
                )
            }
            uri
        } catch (e: Exception) {
            Log.w(TAG, "insertMediaStore failed (files=$useFiles): ${e.message}")
            null
        }
    }
}
