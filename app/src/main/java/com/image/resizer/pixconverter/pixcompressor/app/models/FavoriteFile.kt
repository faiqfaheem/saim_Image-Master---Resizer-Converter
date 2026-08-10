package com.image.resizer.pixconverter.pixcompressor.app.models

import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Represents a user-favorited image file.
 */
@Parcelize
data class FavoriteFile(
    val id: Long = System.currentTimeMillis(),
    val uri: Uri,
    val name: String = "",
    val size: Long = 0L,
    val mimeType: String = "",
    val dateAdded: Long = System.currentTimeMillis()
) : Parcelable
