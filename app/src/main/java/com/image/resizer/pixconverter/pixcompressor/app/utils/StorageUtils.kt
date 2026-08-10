package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * Utility for storage-related queries.
 */
object StorageUtils {

    /**
     * Returns available free space on external storage in bytes.
     */
    fun getAvailableSpace(): Long {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        return stat.availableBlocksLong * stat.blockSizeLong
    }

    /**
     * Returns the total space of external storage in bytes.
     */
    fun getTotalSpace(): Long {
        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        return stat.blockCountLong * stat.blockSizeLong
    }

    /**
     * Returns the app's cache directory size in bytes.
     */
    fun getCacheSize(context: Context): Long {
        var size = 0L
        context.cacheDir.listFiles()?.forEach { size += it.length() }
        return size
    }

    /**
     * Checks whether a custom save location URI is still valid.
     */
    fun isSaveLocationValid(context: Context, uriString: String): Boolean {
        if (uriString.isEmpty()) return false
        return try {
            val uri = Uri.parse(uriString)
            val doc = DocumentFile.fromTreeUri(context, uri)
            doc?.isDirectory == true && doc.canWrite()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Verifies a given URI is accessible and writable.
     */
    fun isUriWritable(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openOutputStream(uri)?.close()
            true
        } catch (_: Exception) {
            false
        }
    }
}
