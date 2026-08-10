package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Utility for sharing files and app links.
 */
object ShareUtils {

    /**
     * Shares a single image URI with a chooser dialog.
     */
    fun shareImage(context: Context, uri: Uri, mimeType: String = "image/*") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Image"))
    }

    /**
     * Shares multiple image URIs.
     */
    fun shareImages(context: Context, uris: ArrayList<Uri>) {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Images"))
    }

    /**
     * Shares the app Play Store link.
     */
    fun shareApp(context: Context) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Image Compressor Converter")
            putExtra(
                Intent.EXTRA_TEXT,
                "Check out this amazing Image Compressor & Converter app!\n${AppConstants.PLAY_STORE_URL}"
            )
        }
        context.startActivity(Intent.createChooser(intent, "Share App"))
    }

    /**
     * Opens a URI in the Play Store.
     */
    fun openPlayStore(context: Context) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}"))
            )
        } catch (_: Exception) {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(AppConstants.PLAY_STORE_URL))
            )
        }
    }

    /**
     * Opens a file with the system's default viewer.
     */
    fun openWith(context: Context, uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open With"))
    }
}
