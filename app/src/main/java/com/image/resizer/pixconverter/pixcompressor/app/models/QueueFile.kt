package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri

/**
 * Represents a single file in the converter queue.
 */
data class QueueFile(
    val uri: Uri,
    val name: String,
    val size: Long,
    var status: Status = Status.READY
) {
    enum class Status { READY, CURRENT, DONE, ERROR }
}