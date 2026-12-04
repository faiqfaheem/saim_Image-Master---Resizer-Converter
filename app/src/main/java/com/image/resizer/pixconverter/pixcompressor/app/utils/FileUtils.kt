package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.documentfile.provider.DocumentFile
import androidx.heifwriter.HeifWriter
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FileUtils {
    private const val TAG = "FileUtils"

    fun getFolderPathFromUri(context: Context, uri: Uri): String {
        val path = uri.path ?: return "Pictures/Image Master"
        return when {
            path.contains("primary:") -> path.substringAfter("primary:").replace("/", " / ")
            path.contains("document/") -> path.substringAfter("document/").replace(":", " / ")
            else -> "Custom Directory"
        }
    }
    fun getFileName(context: Context, uri: Uri): String {
        var name = ""
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && idx >= 0) name = cursor.getString(idx)
            }
        }
        if (name.isBlank()) name = uri.lastPathSegment ?: "image"
        return name
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        return runCatching {
            if (uri.scheme == "file") return File(uri.path ?: "").length()
            var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && idx >= 0) size = cursor.getLong(idx)
            }
            if (size <= 0L) {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { size = it.statSize }
            }
            size
        }.getOrDefault(0L)
    }

    fun getMimeType(context: Context, uri: Uri): String =
        context.contentResolver.getType(uri) ?: AppConstants.MIME_IMAGE_JPEG

    fun getImageDimensions(context: Context, uri: Uri): Pair<Int, Int> {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            opts.outWidth to opts.outHeight
        }.getOrDefault(0 to 0)
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt()
            .coerceIn(0, units.size - 1)
        val df = DecimalFormat("#,##0.##")
        return "${df.format(bytes / 1024.0.pow(digitGroups.toDouble()))} ${units[digitGroups]}"
    }

    fun getRelativeTime(timestamp: Long): String {
        val diff = System.currentTimeMillis() - timestamp
        return when {
            diff < 60_000      -> "Just now"
            diff < 3_600_000   -> "${diff / 60_000}m ago"
            diff < 86_400_000  -> "${diff / 3_600_000}h ago"
            diff < 604_800_000 -> "${diff / 86_400_000}d ago"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestamp))
        }
    }

    fun createTempFile(context: Context, prefix: String, extension: String): File =
        File.createTempFile(prefix, ".$extension", context.cacheDir)

    fun createOutputFile(
        context: Context,
        fileName: String,
        mimeType: String,
        saveLocationUri: Uri? = null
    ): Uri? {
        return runCatching {
            if (saveLocationUri != null) {
                val dir = DocumentFile.fromTreeUri(context, saveLocationUri) ?: return null
                dir.findFile(fileName)?.delete()
                dir.createFile(mimeType, fileName)?.uri
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                createOutputFileViaMediaStore(context, fileName, mimeType)
            } else {
                createOutputFileLegacy(fileName, mimeType)?.let { Uri.fromFile(it) }
            }
        }.getOrElse {
            Log.e(TAG, "createOutputFile failed for $fileName", it)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createOutputFileViaMediaStore(
        context: Context,
        fileName: String,
        mimeType: String
    ): Uri? {
        val isPdf = mimeType.equals(AppConstants.MIME_PDF, ignoreCase = true)
        val isTiff = mimeType.equals("image/tiff", ignoreCase = true)
        val isBmp  = mimeType.equals("image/bmp", ignoreCase = true)

        val directory = if (isPdf) Environment.DIRECTORY_DOCUMENTS
        else Environment.DIRECTORY_PICTURES

        val collection = when {
            isPdf || isTiff || isBmp ->
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else ->
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH,
                "$directory/${AppConstants.DEFAULT_OUTPUT_FOLDER}")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = context.contentResolver.insert(collection, values) ?: return null

        val pending = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        context.contentResolver.update(uri, pending, null, null)

        return uri
    }

    @Suppress("DEPRECATION")
    private fun createOutputFileLegacy(fileName: String, mimeType: String): File? {
        val isPdf = mimeType.equals(AppConstants.MIME_PDF, ignoreCase = true)
        val baseDir = if (isPdf)
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        else
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(baseDir, AppConstants.DEFAULT_OUTPUT_FOLDER)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, fileName)
    }

    fun generateOutputFileName(
        originalName: String,
        suffix: String,
        extension: String
    ): String {
        val base = originalName.substringBeforeLast(".")
        val prefix = runCatching { PaperUtils.getFilenamePrefix() }
            .getOrDefault(AppConstants.DEFAULT_FILENAME_PREFIX)
            .trim()
        val prefixedBase = if (prefix.isNotBlank() && !base.startsWith(prefix, ignoreCase = true)) {
            "${prefix}_$base"
        } else {
            base
        }
        val ts = System.currentTimeMillis()
        return if (suffix.isBlank()) "${prefixedBase}_$ts.$extension"
        else "${prefixedBase}_${suffix}_$ts.$extension"
    }

    fun getExtension(fileName: String): String =
        fileName.substringAfterLast(".", "jpg").lowercase()

    fun formatToExtension(format: String): String = AppConstants.formatToExtension(format)

    fun formatToMimeType(format: String): String = AppConstants.formatToMimeType(format)

    fun copyStream(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long = -1L,
        onProgress: ((Int) -> Unit)? = null
    ) {
        val buffer = ByteArray(8192)
        var bytesCopied = 0L
        var bytesRead: Int
        while (input.read(buffer).also { bytesRead = it } != -1) {
            output.write(buffer, 0, bytesRead)
            bytesCopied += bytesRead
            if (totalBytes > 0 && onProgress != null) {
                onProgress((bytesCopied * 100 / totalBytes).toInt().coerceIn(0, 100))
            }
        }
        output.flush()
    }

    fun clearCache(context: Context): Long {
        var cleared = 0L
        context.cacheDir.listFiles()?.forEach { file ->
            cleared += file.length()
            file.deleteRecursively()
        }
        return cleared
    }

    @RequiresApi(Build.VERSION_CODES.P)
    fun saveBitmapAsHeic(
        bitmap: Bitmap,
        outputFile: File,
        quality: Int = 90
    ) {
        val src = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false)

        val writer = HeifWriter.Builder(
            outputFile.absolutePath,
            src.width, src.height,
            HeifWriter.INPUT_MODE_BITMAP
        )
            .setQuality(quality.coerceIn(0, 100))
            .setMaxImages(1)
            .setPrimaryIndex(0)
            .build()

        writer.start()
        try {
            writer.addBitmap(src)
            writer.stop(10_000)
        } finally {
            writer.close()
            if (src !== bitmap) src.recycle()
        }
    }
}