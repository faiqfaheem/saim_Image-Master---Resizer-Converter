package com.image.resizer.pixconverter.pixcompressor.app.utils

import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Input validation utilities.
 */
object ValidationUtils {

    fun isValidQuality(quality: Int): Boolean = quality in 1..100

    fun isValidDimension(value: Int): Boolean = value in 1..AppConstants.MAX_IMAGE_DIMENSION

    fun isValidTargetKb(kb: Int): Boolean = kb in 1..102400 // Max 100 MB in KB

    fun isValidFileName(name: String): Boolean {
        if (name.isBlank()) return false
        val forbidden = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
        return !name.any { it in forbidden }
    }

    fun isSupportedInputFormat(mimeType: String): Boolean {
        val supported = setOf(
            "image/jpeg", "image/jpg", "image/png", "image/webp",
            "image/bmp", "image/heic", "image/heif", "image/tiff",
            "application/pdf"
        )
        return mimeType.lowercase() in supported
    }
}
