package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.models.ConversionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException

object ImageConverter {

    private const val TAG = "ImageConverter"

    val SUPPORTED_FORMATS = listOf(
        "JPG", "JPEG", "PNG", "WEBP", "AVIF", "HEIC",
        "GIF", "ICO", "PSD", "TGA", "SVG", "BMP", "TIFF", "PDF"
    )

    suspend fun convert(
        context: Context,
        sourceUri: Uri,
        targetFormat: String,
        quality: Int = 90,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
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

        val decoded = decodeBitmapWithRotation(context, sourceUri)
            ?: throw IllegalArgumentException("Could not decode image: $sourceUri")

        val bitmap = scaleIfRequested(decoded, targetWidth, targetHeight)

        ensureActive()
        onProgress(50)

        val extension = resolveExtension(fmt)
        val mimeType = resolveMimeType(fmt)
        val outputName = FileUtils.generateOutputFileName(originalName, "converted", extension)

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
                        "AVIF" -> AvifWriter.write(bitmap, out, quality.coerceIn(1, 100))
                        "GIF"  -> GifWriter.write(bitmap, out)
                        "ICO"  -> IcoWriter.write(bitmap, out)
                        "PSD"  -> PsdWriter.write(bitmap, out)
                        "TGA"  -> TgaWriter.write(bitmap, out)
                        "SVG"  -> SvgWriter.write(bitmap, out, quality.coerceIn(1, 100))
                        "BMP"  -> BmpWriter.write(bitmap, out)
                        "TIFF" -> TiffWriter.write(bitmap, out)
                        else   -> {
                            val encodeQuality = if (fmt == "PNG") 100 else quality.coerceIn(1, 100)
                            val compressFormat = resolveCompressFormat(fmt, encodeQuality)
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

        val outputUri = copyToMediaStore(context, tempFile, outputName, mimeType, fmt)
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

        val outputName = FileUtils.generateOutputFileName(originalName, "converted", "pdf")
        val tempFile = File(context.cacheDir, outputName)

        writeBitmapsToPdfFile(listOf(bitmap), tempFile)
        bitmap.recycle()

        onProgress(80)

        val outputUri = copyToMediaStore(context, tempFile, outputName, "application/pdf", "PDF")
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

        val outputUri = copyToMediaStore(context, tempFile, name, "application/pdf", "PDF")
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

    // ─── PDF pages → images (JPG / PNG / WEBP) ───────────────────────────────

    suspend fun convertPdfToImages(
        context: Context,
        pdfUri: Uri,
        quality: Int = 90,
        targetFormat: String = "JPG",
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): List<Uri> = withContext(Dispatchers.IO) {
        val outputUris = mutableListOf<Uri>()
        val pdfName = getFileName(context, pdfUri).substringBeforeLast('.')
        val fmt = targetFormat.trim().uppercase().takeIf { it in setOf("JPG", "PNG", "WEBP") } ?: "JPG"
        val ext = resolveExtension(fmt)
        val mime = resolveMimeType(fmt)
        val compressFmt = resolveCompressFormat(fmt, quality)

        context.contentResolver.openFileDescriptor(pdfUri, "r")?.use { fd ->
            val renderer = android.graphics.pdf.PdfRenderer(fd)
            val pageCount = renderer.pageCount

            for (i in 0 until pageCount) {
                ensureActive()
                onProgress(i, pageCount)

                val page = renderer.openPage(i)
                val renderW = (page.width * 2).coerceIn(1, 4096)
                val renderH = (page.height * 2).coerceIn(1, 4096)
                val bitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(
                    bitmap, null, null,
                    android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                )
                page.close()

                val outputName = FileUtils.generateOutputFileName(pdfName, "page_${i + 1}", ext)
                val tempFile = File(context.cacheDir, outputName)
                tempFile.outputStream().use { out ->
                    bitmap.compress(compressFmt, if (fmt == "PNG") 100 else quality.coerceIn(1, 100), out)
                    out.flush()
                }
                bitmap.recycle()

                val uri = copyToMediaStore(context, tempFile, outputName, mime, fmt)
                tempFile.delete()
                if (uri != null) outputUris.add(uri)
            }
            renderer.close()
            onProgress(pageCount, pageCount)
        } ?: throw IOException("Could not open PDF: $pdfUri")

        outputUris
    }

    // ─── Copy temp file → MediaStore (with safe Documents/Files fallback) ────

    private fun copyToMediaStore(
        context: Context,
        tempFile: File,
        name: String,
        mimeType: String,
        format: String = ""
    ): Uri? {
        val fmt = format.uppercase()
        val nonGalleryFormat = fmt in setOf("PDF", "PSD", "TGA", "ICO", "SVG") ||
            mimeType == "application/pdf"

        if (!nonGalleryFormat) {
            // Try standard Pictures/Image Master via Images collection first
            insertIntoMediaStore(
                context = context,
                tempFile = tempFile,
                name = name,
                mimeType = mimeType,
                useFilesCollection = false,
                folder = Environment.DIRECTORY_PICTURES
            )?.let { return it }
        }

        // Non-gallery / specialized formats (or fallback if Images collection rejects MIME like AVIF/TIFF)
        return insertIntoMediaStore(
            context = context,
            tempFile = tempFile,
            name = name,
            mimeType = mimeType,
            useFilesCollection = true,
            folder = Environment.DIRECTORY_DOCUMENTS
        )
    }

    private fun insertIntoMediaStore(
        context: Context,
        tempFile: File,
        name: String,
        mimeType: String,
        useFilesCollection: Boolean,
        folder: String
    ): Uri? {
        return try {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/${AppConstants.DEFAULT_OUTPUT_FOLDER}")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val collection = if (useFilesCollection) {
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

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tempFile).use { inp -> inp.copyTo(out) }
                out.flush()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null
                )
            }
            uri
        } catch (e: Exception) {
            Log.w(TAG, "insertIntoMediaStore failed for $name (files=$useFilesCollection): ${e.message}")
            null
        }
    }

    private fun scaleIfRequested(src: Bitmap, targetWidth: Int?, targetHeight: Int?): Bitmap {
        val reqW = targetWidth?.takeIf { it > 0 }
        val reqH = targetHeight?.takeIf { it > 0 }
        if (reqW == null && reqH == null) return src

        val outW: Int
        val outH: Int
        when {
            reqW != null && reqH != null -> {
                outW = reqW.coerceIn(1, 8192)
                outH = reqH.coerceIn(1, 8192)
            }
            reqW != null -> {
                outW = reqW.coerceIn(1, 8192)
                outH = (src.height.toFloat() * outW / src.width).toInt().coerceIn(1, 8192)
            }
            else -> {
                outH = reqH!!.coerceIn(1, 8192)
                outW = (src.width.toFloat() * outH / src.height).toInt().coerceIn(1, 8192)
            }
        }

        if (outW == src.width && outH == src.height) return src
        val scaled = Bitmap.createScaledBitmap(src, outW, outH, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    // ─── Format helpers ───────────────────────────────────────────────────────

    private fun resolveCompressFormat(format: String, quality: Int = 90): Bitmap.CompressFormat {
        return when (format) {
            "PNG"  -> Bitmap.CompressFormat.PNG
            "WEBP" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (quality >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS
                else Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            }
            else   -> Bitmap.CompressFormat.JPEG
        }
    }

    private fun resolveExtension(format: String): String = AppConstants.formatToExtension(format)

    private fun resolveMimeType(format: String): String = AppConstants.formatToMimeType(format)

    private fun decodeBitmapWithRotation(context: Context, uri: Uri): Bitmap? {
        return UniversalImageDecoder.decodeUri(context, uri)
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
        } catch (_: Exception) { 0L }
    }

    private fun getExtension(name: String): String = name.substringAfterLast('.', "jpg")
}
