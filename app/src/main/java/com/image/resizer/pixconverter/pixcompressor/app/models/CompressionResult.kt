package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Result of a compression operation.
 */
@Parcelize
data class CompressionResult(
    val originalUri: Uri,
    val compressedUri: Uri,
    val originalSize: Long,
    val compressedSize: Long,
    val quality: Int,
    val width: Int,
    val height: Int,
    val fileName: String,
    val durationMs: Long = 0L
) : Parcelable {
    val savedBytes: Long get() = (originalSize - compressedSize).coerceAtLeast(0L)
    val compressionRatio: Float get() = if (originalSize > 0) compressedSize.toFloat() / originalSize.toFloat() else 1f
    val reductionPercent: Int get() = ((1f - compressionRatio) * 100).toInt().coerceIn(0, 100)
}
