package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.RawValue

/**
 * Represents a single task within a batch operation.
 */
@Parcelize
data class BatchTask(
    val id: Long = System.currentTimeMillis(),
    val sourceUri: Uri,
    val fileName: String,
    val operationType: String,
    var status: String = Status.PENDING,
    var progress: Int = 0,
    var errorMessage: String? = null,
    var resultUri: Uri? = null,
    var originalSize: Long = 0L,
    var processedSize: Long = 0L
) : Parcelable {

    object Status {
        const val PENDING = "pending"
        const val PROCESSING = "processing"
        const val COMPLETED = "completed"
        const val FAILED = "failed"
        const val CANCELLED = "cancelled"
    }

    object Type {
        const val COMPRESS = "compress"
        const val CONVERT = "convert"
        const val RESIZE = "resize"
    }

    val isCompleted: Boolean get() = status == Status.COMPLETED
    val isFailed: Boolean get() = status == Status.FAILED
    val isPending: Boolean get() = status == Status.PENDING
}
