package com.image.resizer.pixconverter.pixcompressor.app.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Represents a predefined aspect ratio option.
 */
@Parcelize
data class AspectRatioModel(
    val label: String,
    val ratioX: Float,
    val ratioY: Float,
    val description: String = "",
    val isOriginal: Boolean = false
) : Parcelable {
    /** Returns the float ratio value */
    val ratio: Float get() = if (ratioY > 0) ratioX / ratioY else 1f

    companion object {
        fun getPresets(): List<AspectRatioModel> = listOf(
            AspectRatioModel("Original", 0f, 0f, "Keep original ratio", isOriginal = true),
            AspectRatioModel("1:1", 1f, 1f, "Square"),
            AspectRatioModel("3:2", 3f, 2f, "Classic Photo"),
            AspectRatioModel("4:3", 4f, 3f, "Standard"),
            AspectRatioModel("5:4", 5f, 4f, "Large Format"),
            AspectRatioModel("16:9", 16f, 9f, "Widescreen HD"),
            AspectRatioModel("21:9", 21f, 9f, "Ultrawide"),
            AspectRatioModel("1080×1080", 1f, 1f, "Instagram Post"),
            AspectRatioModel("9:16", 9f, 16f, "Instagram Story"),
            AspectRatioModel("820×312", 820f, 312f, "Facebook Cover"),
            AspectRatioModel("1280×720", 1280f, 720f, "YouTube Thumbnail"),
            AspectRatioModel("9:16", 9f, 16f, "WhatsApp Status")
        )
    }
}
