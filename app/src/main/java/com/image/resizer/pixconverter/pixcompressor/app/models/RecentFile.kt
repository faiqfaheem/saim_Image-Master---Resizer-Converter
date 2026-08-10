package com.image.resizer.pixconverter.pixcompressor.app.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class RecentFile(
    val id: Long = System.currentTimeMillis(),
    val name: String = "",
    val uri: String = "",
    val originalSize: Long = 0L,
    val processedSize: Long = 0L,
    val operationType: OperationType = OperationType.COMPRESS,
    val dateProcessed: Long = System.currentTimeMillis()
) : Parcelable {

    enum class OperationType {
        COMPRESS, CONVERT, RESIZE, CROP, ROTATE, ASPECT
    }

    val savedBytes: Long get() = (originalSize - processedSize).coerceAtLeast(0L)

    val savedPercent: Int
        get() = if (originalSize > 0)
            ((savedBytes.toFloat() / originalSize) * 100).toInt().coerceIn(0, 100)
        else 0

    val isSmaller: Boolean get() = processedSize < originalSize

    val operationLabel: String
        get() = when (operationType) {
            OperationType.COMPRESS -> "Compressed"
            OperationType.CONVERT  -> "Converted"
            OperationType.RESIZE   -> "Resized"
            OperationType.CROP     -> "Cropped"
            OperationType.ROTATE   -> "Rotated"
            OperationType.ASPECT   -> "Aspect Ratio"
        }
}