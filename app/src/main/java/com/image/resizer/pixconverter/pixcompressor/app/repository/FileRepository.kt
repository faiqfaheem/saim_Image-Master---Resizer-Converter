package com.image.resizer.pixconverter.pixcompressor.app.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class FileRepository {
    suspend fun getRecentFiles(): List<RecentFile> = withContext(Dispatchers.IO) {
        runCatching { PaperUtils.getRecentFiles() }.getOrDefault(emptyList())
    }

    suspend fun addRecentFile(file: RecentFile) = withContext(Dispatchers.IO) {
        runCatching { PaperUtils.addRecentFile(file) }
    }

    suspend fun removeRecentFile(file: RecentFile) = withContext(Dispatchers.IO) {
        runCatching { PaperUtils.removeRecentFile(file) }
    }

    suspend fun clearRecentFiles() = withContext(Dispatchers.IO) {
        runCatching { PaperUtils.clearRecentFiles() }
    }

    suspend fun getSavedFiles(context: Context): List<RecentFile> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val results = LinkedHashMap<String, RecentFile>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStoreFolder(
                context = appCtx,
                collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                out = results
            )
            queryMediaStoreFolder(
                context = appCtx,
                collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                out = results
            )
        } else {
            queryLegacyFolders(out = results)
        }

        // Also scan custom SAF save location if the user configured one in Settings
        val customTreeStr = runCatching { PaperUtils.getSaveLocationUri() }.getOrDefault("")
        if (customTreeStr.isNotEmpty()) {
            querySafFolder(appCtx, customTreeStr.toUri(), results)
        }

        results.values.sortedByDescending { it.dateProcessed }
    }

    suspend fun deleteSavedFile(context: Context, file: RecentFile): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val uri = runCatching { file.uri.toUri() }.getOrNull() ?: return@withContext false
        val deleted = when (uri.scheme) {
            "content" -> {
                val docDeleted = runCatching {
                    DocumentFile.fromSingleUri(appCtx, uri)?.delete() == true
                }.getOrDefault(false)
                if (docDeleted) true else runCatching {
                    appCtx.contentResolver.delete(uri, null, null) > 0
                }.getOrDefault(false)
            }
            "file" -> runCatching { uri.path?.let { File(it).delete() } == true }.getOrDefault(false)
            else -> false
        }
        if (deleted) {
            runCatching { PaperUtils.removeRecentFile(file) }
        }
        deleted
    }

    private fun queryMediaStoreFolder(
        context: Context,
        collection: Uri,
        out: MutableMap<String, RecentFile>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.RELATIVE_PATH
        )
        val selection =
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        val selectionArgs = arrayOf("%${AppConstants.DEFAULT_OUTPUT_FOLDER}%")
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)
                ?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                    val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: continue
                        val size = cursor.getLong(sizeCol)
                        if (size <= 0L) continue
                        val dateMs = cursor.getLong(dateCol) * 1000L
                        val mime = cursor.getString(mimeCol) ?: ""
                        val itemUri = ContentUris.withAppendedId(collection, id)
                        val dedupeKey = "${name.lowercase()}_$size"
                        if (dedupeKey in out) continue

                        out[dedupeKey] = RecentFile(
                            id = id,
                            name = name,
                            uri = itemUri.toString(),
                            originalSize = size,
                            processedSize = size,
                            operationType = inferOpType(name),
                            dateProcessed = dateMs
                        )
                    }
                }
        }
    }

    private fun queryLegacyFolders(out: MutableMap<String, RecentFile>) {
        @Suppress("DEPRECATION")
        val dirs = listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), AppConstants.DEFAULT_OUTPUT_FOLDER),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), AppConstants.DEFAULT_OUTPUT_FOLDER)
        )
        dirs.filter { it.exists() && it.isDirectory }.forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (!f.isFile || f.length() <= 0L) return@forEach
                val dedupeKey = "${f.name.lowercase()}_${f.length()}"
                if (dedupeKey in out) return@forEach
                out[dedupeKey] = RecentFile(
                    id = f.absolutePath.hashCode().toLong(),
                    name = f.name,
                    uri = Uri.fromFile(f).toString(),
                    originalSize = f.length(),
                    processedSize = f.length(),
                    operationType = inferOpType(f.name),
                    dateProcessed = f.lastModified()
                )
            }
        }
    }

    private fun querySafFolder(context: Context, treeUri: Uri, out: MutableMap<String, RecentFile>) {
        runCatching {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return
            root.listFiles().forEach { doc ->
                val name = doc.name ?: return@forEach
                val size = doc.length()
                if (!doc.isFile || size <= 0L) return@forEach
                val dedupeKey = "${name.lowercase()}_$size"
                if (dedupeKey in out) return@forEach
                out[dedupeKey] = RecentFile(
                    id = doc.uri.toString().hashCode().toLong(),
                    name = name,
                    uri = doc.uri.toString(),
                    originalSize = size,
                    processedSize = size,
                    operationType = inferOpType(name),
                    dateProcessed = doc.lastModified()
                )
            }
        }
    }

    private fun formatBadge(name: String, mime: String): String {
        val ext = name.substringAfterLast('.', "").uppercase()
        if (ext.isNotEmpty() && ext.length <= 5) return ext
        return mime.substringAfterLast('/', "FILE").uppercase()
    }

    private fun inferOpType(name: String): RecentFile.OperationType {
        val lower = name.lowercase()
        return when {
            lower.contains("convert") || lower.endsWith(".pdf") -> RecentFile.OperationType.CONVERT
            lower.contains("resize") -> RecentFile.OperationType.RESIZE
            lower.contains("crop") -> RecentFile.OperationType.CROP
            lower.contains("rotate") -> RecentFile.OperationType.ROTATE
            lower.contains("aspect") -> RecentFile.OperationType.ASPECT
            else -> RecentFile.OperationType.COMPRESS
        }
    }

    suspend fun searchRecentFiles(query: String): List<RecentFile> {
        return getRecentFiles().filter { file ->
            file.name.contains(query, ignoreCase = true) ||
                file.operationType.name.contains(query, ignoreCase = true) ||
                file.operationLabel.contains(query, ignoreCase = true)
        }
    }

    suspend fun sortRecentByDate(ascending: Boolean = false): List<RecentFile> {
        val files = getRecentFiles()
        return if (ascending) files.sortedBy { it.dateProcessed }
        else files.sortedByDescending { it.dateProcessed }
    }

    suspend fun sortRecentBySize(ascending: Boolean = false): List<RecentFile> {
        val files = getRecentFiles()
        return if (ascending) files.sortedBy { it.processedSize }
        else files.sortedByDescending { it.processedSize }
    }

    suspend fun getStats(): Map<String, Any> = withContext(Dispatchers.IO) {
        runCatching {
            mapOf(
                "compressed" to PaperUtils.getTotalCompressed(),
                "converted"  to PaperUtils.getTotalConverted(),
                "resized"    to PaperUtils.getTotalResized(),
                "savedSpace" to PaperUtils.getTotalSavedSpace()
            )
        }.getOrDefault(emptyMap())
    }
}
