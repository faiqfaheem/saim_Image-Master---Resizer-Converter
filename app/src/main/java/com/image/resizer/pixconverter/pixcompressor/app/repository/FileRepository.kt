package com.image.resizer.pixconverter.pixcompressor.app.repository

import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class FileRepository {
    suspend fun getRecentFiles(): List<RecentFile> = withContext(Dispatchers.Main) {
        runCatching { PaperUtils.getRecentFiles() }.getOrDefault(emptyList())
    }

    suspend fun addRecentFile(file: RecentFile) = withContext(Dispatchers.Main) {
        runCatching { PaperUtils.addRecentFile(file) }
    }

    suspend fun removeRecentFile(file: RecentFile) = withContext(Dispatchers.Main) {
        runCatching { PaperUtils.removeRecentFile(file) }
    }

    suspend fun clearRecentFiles() = withContext(Dispatchers.Main) {
        runCatching { PaperUtils.clearRecentFiles() }
    }

    suspend fun searchRecentFiles(query: String): List<RecentFile> {
        return getRecentFiles().filter { file ->
            file.name.contains(query, ignoreCase = true) ||
                    // operationType is an enum — compare against its name string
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

    suspend fun getStats(): Map<String, Any> = withContext(Dispatchers.Main) {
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