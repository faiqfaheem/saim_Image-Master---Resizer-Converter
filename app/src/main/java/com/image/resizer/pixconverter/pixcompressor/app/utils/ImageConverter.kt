package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.image.resizer.pixconverter.pixcompressor.app.models.ConversionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException

object ImageConverter {

    private const val TAG = "ImageConverter"

    val SUPPORTED_FORMATS = listOf("JPG", "JPEG", "PNG", "WEBP", "BMP", "TIFF", "HEIC", "PDF")

    suspend fun convert(
        context: Context,
        sourceUri: Uri,
        targetFormat: String,
        quality: Int = 90,
        onProgress: (Int) -> Unit = {}
    ): ConversionResult = withContext(Dispatchers.IO) {

        val fmt = targetFormat.trim().uppercase()
        val startTime = System.currentTimeMillis()
        val originalName = getFileName(context, sourceUri)
        val originalSize = getFileSize(context, sourceUri)

        onProgress(10)

        if (fmt == "PDF") {
            return@withContext singleImageToPdf(
                context, sourceUri, originalName, originalSize, startTime, onProgress
            )
        }

        onProgress(25)

        val bitmap = decodeBitmapWithRotation(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode image: $sourceUri")

        ensureActive()
        onProgress(50)

        val extension = resolveExtension(fmt)
        val mimeType = resolveMimeType(fmt)
        val outputName = generateOutputName(originalName, "converted", extension)

        val tempFile = File(context.cacheDir, outputName)
        try {
            if (fmt == "HEIC") {
                if (!HeicWriter.isSupported()) {
                    bitmap.recycle()
                    throw UnsupportedOperationException(
                        "HEIC encoding is not supported on this device"
                    )
                }
                HeicWriter.write(context, bitmap, tempFile, quality.coerceIn(0, 100))
                bitmap.recycle()
            } else {
                tempFile.outputStream().use { out ->
                    when (fmt) {
                        "BMP"  -> BmpWriter.write(bitmap, out)
                        "TIFF" -> TiffWriter.write(bitmap, out)
                        else   -> {
                            val compressFormat = resolveCompressFormat(fmt)
                            val encodeQuality = if (fmt == "PNG") 100 else quality.coerceIn(1, 100)
                            val ok = bitmap.compress(compressFormat, encodeQuality, out)
                            out.flush()
                            if (!ok) throw IOException("Bitmap.compress failed for $fmt")
                        }
                    }
                }
                bitmap.recycle()
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }

        ensureActive()
        onProgress(80)

        // Copy temp file → MediaStore
        val outputUri = copyToMediaStore(context, tempFile, outputName, mimeType)
            ?: throw IllegalStateException("Could not save $outputName to storage")

        tempFile.delete()

        onProgress(100)

        ConversionResult(
            originalUri = sourceUri,
            convertedUri = outputUri,
            originalFormat = getExtension(originalName).uppercase(),
            convertedFormat = fmt,
            originalSize = originalSize,
            convertedSize = getFileSize(context, outputUri),
            fileName = outputName,
            durationMs = System.currentTimeMillis() - startTime
        )
    }

    // ─── Single image → single-page PDF ──────────────────────────────────────

    private fun singleImageToPdf(
        context: Context,
        sourceUri: Uri,
        originalName: String,
        originalSize: Long,
        startTime: Long,
        onProgress: (Int) -> Unit
    ): ConversionResult {
        onProgress(20)

        val bitmap = decodeBitmapWithRotation(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode image for PDF: $sourceUri")

        onProgress(50)

        val outputName = generateOutputName(originalName, "converted", "pdf")
        val tempFile = File(context.cacheDir, outputName)

        writeBitmapsToPdfFile(listOf(bitmap), tempFile)
        bitmap.recycle()

        onProgress(80)

        val outputUri = copyToMediaStore(context, tempFile, outputName, "application/pdf")
            ?: throw IllegalStateException("Could not save PDF to storage")

        tempFile.delete()
        onProgress(100)

        return ConversionResult(
            originalUri = sourceUri,
            convertedUri = outputUri,
            originalFormat = getExtension(originalName).uppercase(),
            convertedFormat = "PDF",
            originalSize = originalSize,
            convertedSize = getFileSize(context, outputUri),
            fileName = outputName,
            durationMs = System.currentTimeMillis() - startTime
        )
    }

    // ─── Multiple images → single merged PDF ─────────────────────────────────

    suspend fun convertImagesToPdf(
        context: Context,
        sourceUris: List<Uri>,
        outputFileName: String = "merged",
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Uri = withContext(Dispatchers.IO) {
        require(sourceUris.isNotEmpty()) { "No images provided" }

        val bitmaps = mutableListOf<Bitmap>()
        sourceUris.forEachIndexed { index, uri ->
            ensureActive()
            onProgress(index, sourceUris.size)
            val bmp = decodeBitmapWithRotation(context, uri)
            if (bmp != null) bitmaps.add(bmp)
            else Log.w(TAG, "Skipping unreadable image $index: $uri")
        }

        if (bitmaps.isEmpty()) throw IllegalStateException("No readable images")

        val name = if (outputFileName.endsWith(".pdf")) outputFileName else "$outputFileName.pdf"
        val tempFile = File(context.cacheDir, name)

        writeBitmapsToPdfFile(bitmaps, tempFile)
        bitmaps.forEach { it.recycle() }

        val outputUri = copyToMediaStore(context, tempFile, name, "application/pdf")
            ?: throw IllegalStateException("Could not save merged PDF")

        tempFile.delete()
        onProgress(sourceUris.size, sourceUris.size)
        outputUri
    }

    // ─── Core PDF writer → temp file ─────────────────────────────────────────

    private fun writeBitmapsToPdfFile(bitmaps: List<Bitmap>, outFile: File) {
        val pdfDocument = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        bitmaps.forEachIndexed { index, bitmap ->
            val pw = bitmap.width.coerceAtMost(14400)
            val ph = bitmap.height.coerceAtMost(14400)
            val pageInfo = PdfDocument.PageInfo.Builder(pw, ph, index + 1).create()
            val page = pdfDocument.startPage(pageInfo)
            page.canvas.drawColor(Color.WHITE)
            if (bitmap.width > 14400 || bitmap.height > 14400) {
                val scale = minOf(pw.toFloat() / bitmap.width, ph.toFloat() / bitmap.height)
                page.canvas.drawBitmap(
                    bitmap, Matrix().apply { postScale(scale, scale) }, paint
                )
            } else {
                page.canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            pdfDocument.finishPage(page)
        }

        outFile.outputStream().use { out ->
            pdfDocument.writeTo(out)
            out.flush()
        }
        pdfDocument.close()
    }

    // ─── PDF pages → images ───────────────────────────────────────────────────

    suspend fun convertPdfToImages(
        context: Context,
        pdfUri: Uri,
        quality: Int = 90,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): List<Uri> = withContext(Dispatchers.IO) {
        val outputUris = mutableListOf<Uri>()
        val pdfName = getFileName(context, pdfUri).removeSuffix(".pdf")

        context.contentResolver.openFileDescriptor(pdfUri, "r")?.use { fd ->
            val renderer = android.graphics.pdf.PdfRenderer(fd)
            val pageCount = renderer.pageCount

            for (i in 0 until pageCount) {
                ensureActive()
                onProgress(i, pageCount)

                val page = renderer.openPage(i)
                val bitmap = Bitmap.createBitmap(
                    page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888
                )
                bitmap.eraseColor(Color.WHITE)
                page.render(
                    bitmap, null, null,
                    android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                )
                page.close()

                val outputName = "${pdfName}_page_${i + 1}_${System.currentTimeMillis()}.jpg"
                val tempFile = File(context.cacheDir, outputName)
                tempFile.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
                    out.flush()
                }
                bitmap.recycle()

                val uri = copyToMediaStore(context, tempFile, outputName, "image/jpeg")
                tempFile.delete()
                if (uri != null) outputUris.add(uri)
            }
            renderer.close()
            onProgress(pageCount, pageCount)
        } ?: throw IOException("Could not open PDF: $pdfUri")

        outputUris
    }

    // ─── Copy temp file → MediaStore ─────────────────────────────────────────

    /**
     * Writes [tempFile] into MediaStore and returns the URI.
     * Using a temp file avoids all IS_PENDING and collection-mismatch issues.
     */
    private fun copyToMediaStore(
        context: Context,
        tempFile: File,
        name: String,
        mimeType: String
    ): Uri? {
        return try {
            val isPdf = mimeType == "application/pdf"

            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val folder = if (isPdf) Environment.DIRECTORY_DOCUMENTS
                    else Environment.DIRECTORY_PICTURES
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Image Master")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            // Always use Images collection for images, Files for PDF
            val collection = if (isPdf) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else
                    MediaStore.Files.getContentUri("external")
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(collection, cv) ?: return null

            // Write bytes
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tempFile).use { inp -> inp.copyTo(out) }
                out.flush()
            }

            // Clear IS_PENDING
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null
                )
            }

            uri
        } catch (e: Exception) {
            Log.e(TAG, "copyToMediaStore failed for $name", e)
            null
        }
    }

    // ─── Format helpers ───────────────────────────────────────────────────────

    private fun resolveCompressFormat(format: String): Bitmap.CompressFormat {
        return when (format) {
            "PNG"  -> Bitmap.CompressFormat.PNG
            "WEBP" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                Bitmap.CompressFormat.WEBP_LOSSLESS
            else
                @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            else   -> Bitmap.CompressFormat.JPEG
        }
    }

    private fun resolveExtension(format: String): String = when (format) {
        "JPG", "JPEG" -> "jpg"
        "PNG"  -> "png"
        "WEBP" -> "webp"
        "BMP"  -> "bmp"
        "TIFF" -> "tiff"
        "HEIC" -> "heic"
        "PDF"  -> "pdf"
        else   -> "jpg"
    }

    private fun resolveMimeType(format: String): String = when (format) {
        "JPG", "JPEG" -> "image/jpeg"
        "PNG"  -> "image/png"
        "WEBP" -> "image/webp"
        "BMP"  -> "image/bmp"
        "TIFF" -> "image/tiff"
        "HEIC" -> "image/heic"
        "PDF"  -> "application/pdf"
        else   -> "image/jpeg"
    }

    private fun decodeBitmapWithRotation(context: Context, uri: Uri): Bitmap? {
        return try {
            val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return null

            val rotation = context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90  -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            if (rotation == 0f) return bitmap
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            bitmap.recycle()
            rotated
        } catch (e: Exception) {
            Log.e(TAG, "decodeBitmapWithRotation failed for $uri", e)
            null
        }
    }

    private fun getFileName(context: Context, uri: Uri): String {
        var name = "image"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && idx >= 0) name = cursor.getString(idx)
        }
        return name
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use {
                it.statSize
            } ?: 0L
        } catch (e: Exception) { 0L }
    }

    private fun getExtension(name: String): String = name.substringAfterLast('.', "jpg")

    private fun generateOutputName(originalName: String, suffix: String, ext: String): String {
        val base = originalName.substringBeforeLast('.')
        val ts = System.currentTimeMillis()
        return if (suffix.isBlank()) "${base}_$ts.$ext" else "${base}_${suffix}_$ts.$ext"
    }
}