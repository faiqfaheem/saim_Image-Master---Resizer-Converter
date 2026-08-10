package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class ResizeResult(
    val originalUri: Uri,
    val resizedUri: Uri,
    val originalWidth: Int,
    val originalHeight: Int,
    val newWidth: Int,
    val newHeight: Int,
    val originalSize: Long,
    val resizedSize: Long,
    val fileName: String,
    val durationMs: Long = 0L
) : Parcelable {

    val savedBytes: Long
        get() = (originalSize - resizedSize).coerceAtLeast(0L)

    val compressionRatio: Float
        get() = if (originalSize > 0) resizedSize.toFloat() / originalSize else 1f

    val reductionPercent: Int
        get() = ((1f - compressionRatio) * 100).toInt().coerceIn(0, 100)

    val scalePercent: Int
        get() = if (originalWidth > 0) (newWidth * 100 / originalWidth) else 100

    val isUpscaled: Boolean
        get() = newWidth > originalWidth || newHeight > originalHeight

    val originalDimensionsLabel: String
        get() = "$originalWidth × $originalHeight"

    val newDimensionsLabel: String
        get() = "$newWidth × $newHeight"
}