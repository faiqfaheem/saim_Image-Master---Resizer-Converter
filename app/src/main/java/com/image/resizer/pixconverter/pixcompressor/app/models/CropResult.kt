package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class CropResult(
    val originalUri: Uri,
    val croppedUri: Uri,
    val croppedSize: Long = 0L,
    val croppedWidth: Int = 0,
    val croppedHeight: Int = 0,
    val fileName: String = "",
    val format: String = ""
) : Parcelable {

    val dimensionsLabel: String
        get() = if (croppedWidth > 0 && croppedHeight > 0)
            "$croppedWidth × $croppedHeight" else ""
}
