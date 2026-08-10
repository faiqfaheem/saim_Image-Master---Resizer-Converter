package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Utility for handling storage and notification permissions across Android versions.
 */
object PermissionUtils {

    /**
     * Returns the list of required storage permissions for the current API level.
     */
    fun getStoragePermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else ->
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
    }

    /**
     * Returns notification permission list (Android 13+).
     */
    fun getNotificationPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyArray()
        }

    /**
     * Checks whether all required storage permissions are granted.
     */
    fun hasStoragePermission(context: Context): Boolean =
        getStoragePermissions().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    /**
     * Checks whether notification permission is granted.
     */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Requests storage permissions from a Fragment.
     */
    fun requestStoragePermissions(
        fragment: Fragment,
        requestCode: Int = AppConstants.REQUEST_PERMISSION
    ) {
        fragment.requestPermissions(getStoragePermissions(), requestCode)
    }

    /**
     * Checks if the user has permanently denied a permission (do not ask again).
     */
    fun isPermanentlyDenied(fragment: Fragment, permission: String): Boolean {
        return !fragment.shouldShowRequestPermissionRationale(permission)
                && ContextCompat.checkSelfPermission(
            fragment.requireContext(), permission
        ) == PackageManager.PERMISSION_DENIED
    }
}
