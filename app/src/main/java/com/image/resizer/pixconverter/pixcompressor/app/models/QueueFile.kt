package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri

/**
 * Represents a single file in the converter / batch processing queue.
 */
data class QueueFile(
    val uri: Uri,
    val name: String,
    val size: Long,
    var status: Status = Status.READY,
    var outputUri: Uri? = null,
    var processedSize: Long = 0L
) {
    enum class Status { READY, CURRENT, DONE, ERROR }
}
