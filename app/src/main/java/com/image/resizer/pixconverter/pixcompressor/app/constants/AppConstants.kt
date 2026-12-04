package com.image.resizer.pixconverter.pixcompressor.app.constants

/**
 * Central constants used throughout the application.
 */
object AppConstants {

    // ─── App Info ─────────────────────────────────────────────────────────────
    const val DEVELOPER_NAME = "Image Tools Studio"
    const val PRIVACY_POLICY_URL = "https://www.example.com/privacy-policy"
    const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.image.resizer.pixconverter.pixcompressor.app"

    // ─── Notification Channels ────────────────────────────────────────────────
    const val CHANNEL_BATCH_PROCESSING = "channel_batch_processing"
    const val CHANNEL_COMPLETION = "channel_completion"

    // ─── Notification IDs ─────────────────────────────────────────────────────
    const val NOTIF_BATCH_COMPRESS = 1001
    const val NOTIF_BATCH_CONVERT = 1002
    const val NOTIF_BATCH_RESIZE = 1003
    const val NOTIF_COMPLETION = 2001

    // ─── WorkManager Tags ─────────────────────────────────────────────────────
    const val WORK_BATCH_COMPRESS = "work_batch_compress"
    const val WORK_BATCH_CONVERT = "work_batch_convert"
    const val WORK_BATCH_RESIZE = "work_batch_resize"

    // ─── WorkManager Input Keys ───────────────────────────────────────────────
    const val KEY_IMAGE_URIS = "key_image_uris"
    const val KEY_QUALITY = "key_quality"
    const val KEY_OUTPUT_FORMAT = "key_output_format"
    const val KEY_TARGET_WIDTH = "key_target_width"
    const val KEY_TARGET_HEIGHT = "key_target_height"
    const val KEY_OUTPUT_DIR = "key_output_dir"
    const val KEY_MAINTAIN_ASPECT = "key_maintain_aspect"
    const val KEY_KEEP_METADATA = "key_keep_metadata"

    // ─── Compression Presets ──────────────────────────────────────────────────
    const val QUALITY_HIGH = 90
    const val QUALITY_MEDIUM = 70
    const val QUALITY_LOW = 40
    const val QUALITY_DEFAULT = 80

    // ─── Max values ───────────────────────────────────────────────────────────
    const val MAX_RECENT_FILES = 50
    const val MAX_BATCH_IMAGES = 100
    const val MAX_IMAGE_DIMENSION = 8192

    // ─── Request Codes ────────────────────────────────────────────────────────
    const val REQUEST_PERMISSION = 100
    const val REQUEST_PICK_IMAGE = 101
    const val REQUEST_PICK_FOLDER = 102
    const val REQUEST_CAMERA = 103

    // ─── Bundle Keys ──────────────────────────────────────────────────────────
    const val BUNDLE_IMAGE_URI = "bundle_image_uri"
    const val BUNDLE_IMAGE_URIS = "bundle_image_uris"
    const val BUNDLE_OPERATION = "bundle_operation"

    // ─── Default Output Folder & Naming ───────────────────────────────────────
    const val DEFAULT_OUTPUT_FOLDER = "Image Master"
    const val DEFAULT_FILENAME_PREFIX = "IMG_MASTER"
    const val DEFAULT_OUTPUT_FORMAT = "JPG"

    // ─── File MIME Types ──────────────────────────────────────────────────────
    const val MIME_IMAGE = "image/*"
    const val MIME_IMAGE_JPEG = "image/jpeg"
    const val MIME_IMAGE_PNG = "image/png"
    const val MIME_IMAGE_WEBP = "image/webp"
    const val MIME_IMAGE_BMP = "image/bmp"
    const val MIME_IMAGE_HEIC = "image/heic"
    const val MIME_IMAGE_AVIF = "image/avif"
    const val MIME_IMAGE_GIF = "image/gif"
    const val MIME_IMAGE_ICO = "image/x-icon"
    const val MIME_IMAGE_PSD = "image/vnd.adobe.photoshop"
    const val MIME_IMAGE_TGA = "image/x-tga"
    const val MIME_IMAGE_SVG = "image/svg+xml"
    const val MIME_PDF = "application/pdf"

    // ─── FileProvider Authority ───────────────────────────────────────────────
    const val FILE_PROVIDER_AUTHORITY = "com.image.resizer.pixconverter.pixcompressor.app.fileprovider"

    // ─── Theme values (stored in PaperDB) ────────────────────────────────────
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val THEME_SYSTEM = "system"

    // ─── Language values ──────────────────────────────────────────────────────
    const val LANGUAGE_ENGLISH = "en"
    const val LANGUAGE_SYSTEM = "system"

    const val FORMAT_JPG = "JPG"
    const val FORMAT_PNG = "PNG"
    const val FORMAT_WEBP = "WEBP"
    const val FORMAT_AVIF = "AVIF"
    const val FORMAT_GIF = "GIF"
    const val FORMAT_ICO = "ICO"
    const val FORMAT_PSD = "PSD"
    const val FORMAT_TGA = "TGA"
    const val FORMAT_SVG = "SVG"
    const val FORMAT_BMP = "BMP"
    const val FORMAT_TIFF = "TIFF"
    const val FORMAT_HEIC = "HEIC"
    const val FORMAT_PDF = "PDF"

    fun formatToExtension(format: String): String = when (format.uppercase()) {
        FORMAT_JPG, "JPEG" -> "jpg"
        FORMAT_PNG -> "png"
        FORMAT_WEBP -> "webp"
        FORMAT_AVIF -> "avif"
        FORMAT_GIF -> "gif"
        FORMAT_ICO -> "ico"
        FORMAT_PSD -> "psd"
        FORMAT_TGA -> "tga"
        FORMAT_SVG -> "svg"
        FORMAT_BMP -> "bmp"
        FORMAT_TIFF -> "tiff"
        FORMAT_HEIC -> "heic"
        FORMAT_PDF -> "pdf"
        else -> "jpg"
    }

    fun formatToMimeType(format: String): String = when (format.uppercase()) {
        FORMAT_JPG, "JPEG" -> "image/jpeg"
        FORMAT_PNG -> "image/png"
        FORMAT_WEBP -> "image/webp"
        FORMAT_AVIF -> "image/avif"
        FORMAT_GIF -> "image/gif"
        FORMAT_ICO -> "image/x-icon"
        FORMAT_PSD -> "image/vnd.adobe.photoshop"
        FORMAT_TGA -> "image/x-tga"
        FORMAT_SVG -> "image/svg+xml"
        FORMAT_BMP -> "image/bmp"
        FORMAT_TIFF -> "image/tiff"
        FORMAT_HEIC -> "image/heic"
        FORMAT_PDF -> "application/pdf"
        else -> "image/jpeg"
    }
}
