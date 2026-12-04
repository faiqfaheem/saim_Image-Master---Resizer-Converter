package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Utility for handling strictly required runtime permissions across Android versions.
 * Note: Photo picking uses Android Photo Picker / SAF (no READ_MEDIA_IMAGES needed).
 */
object PermissionUtils {

    fun getRequiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.P ->
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else -> emptyArray()
    }

    fun hasAllRequiredPermissions(context: Context): Boolean =
        getRequiredPermissions().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
