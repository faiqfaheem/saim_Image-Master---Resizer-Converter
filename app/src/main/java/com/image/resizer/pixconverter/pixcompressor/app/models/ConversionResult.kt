package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class ConversionResult(
    val originalUri: Uri,
    val convertedUri: Uri,
    val originalFormat: String = "",
    val convertedFormat: String = "",
    val originalSize: Long = 0L,
    val convertedSize: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val fileName: String = "",
    val durationMs: Long = 0L
) : Parcelable {

    val targetFormat: String get() = convertedFormat

    val format: String get() = convertedFormat

    val sizeDiff: Long get() = convertedSize - originalSize

    val savedBytes: Long get() = (originalSize - convertedSize).coerceAtLeast(0L)

    val reductionPercent: Int
        get() = if (originalSize > 0) {
            (((originalSize - convertedSize).toFloat() / originalSize) * 100)
                .toInt().coerceIn(0, 100)
        } else 0

    val isSmaller: Boolean get() = convertedSize < originalSize

    val dimensionsLabel: String
        get() = if (width > 0 && height > 0) "$width × $height" else ""

    val conversionLabel: String
        get() = if (originalFormat.isNotEmpty() && convertedFormat.isNotEmpty())
            "$originalFormat → $convertedFormat" else convertedFormat
}