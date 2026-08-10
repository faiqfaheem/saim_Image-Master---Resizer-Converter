package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Detailed information about an image file.
 */
@Parcelize
data class ImageInfo(
    val uri: Uri,
    val name: String = "",
    val size: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val format: String = "",
    val dateModified: Long = 0L,
    val hasExif: Boolean = false
) : Parcelable {
    /** Human-readable resolution string */
    val resolution: String get() = "${width}×${height}"

    /** Aspect ratio as a float */
    val aspectRatio: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 1f
}
