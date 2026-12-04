package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Utility for sharing files and app links with smart MIME detection.
 */
object ShareUtils {

    fun detectMimeType(context: Context, uri: Uri, fileName: String = ""): String {
        val lower = fileName.lowercase()
        if (lower.endsWith(".pdf")) return AppConstants.MIME_PDF
        if (lower.endsWith(".png")) return AppConstants.MIME_IMAGE_PNG
        if (lower.endsWith(".webp")) return AppConstants.MIME_IMAGE_WEBP
        if (lower.endsWith(".avif")) return AppConstants.MIME_IMAGE_AVIF
        if (lower.endsWith(".gif")) return AppConstants.MIME_IMAGE_GIF
        if (lower.endsWith(".ico")) return AppConstants.MIME_IMAGE_ICO
        if (lower.endsWith(".psd")) return AppConstants.MIME_IMAGE_PSD
        if (lower.endsWith(".tga")) return AppConstants.MIME_IMAGE_TGA
        if (lower.endsWith(".svg")) return AppConstants.MIME_IMAGE_SVG
        if (lower.endsWith(".bmp")) return AppConstants.MIME_IMAGE_BMP
        if (lower.endsWith(".tiff") || lower.endsWith(".tif")) return "image/tiff"
        if (lower.endsWith(".heic") || lower.endsWith(".heif")) return AppConstants.MIME_IMAGE_HEIC
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return AppConstants.MIME_IMAGE_JPEG
        return runCatching { context.contentResolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: AppConstants.MIME_IMAGE
    }

    fun isPdfFile(context: Context, uri: Uri, fileName: String = ""): Boolean {
        return detectMimeType(context, uri, fileName).equals(AppConstants.MIME_PDF, ignoreCase = true)
    }

    /**
     * Shares a single file URI (image or PDF) with a chooser dialog.
     */
    fun shareImage(context: Context, uri: Uri, mimeType: String = "image/*") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val title = if (mimeType == AppConstants.MIME_PDF) "Share PDF" else "Share Image"
        context.startActivity(Intent.createChooser(intent, title))
    }

    /**
     * Shares multiple file URIs (supports images and mixed PDFs).
     */
    fun shareImages(context: Context, uris: ArrayList<Uri>, mimeType: String = "image/*") {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimeType
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Files"))
    }

    /**
     * Shares the app Play Store link.
     */
    fun shareApp(context: Context) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Image Master - Resizer & Converter")
            putExtra(
                Intent.EXTRA_TEXT,
                "Check out Image Master — fast offline Image Compressor, Converter, Resizer & Batch Studio!\n${AppConstants.PLAY_STORE_URL}"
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
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Open With"))
        }
    }
}
