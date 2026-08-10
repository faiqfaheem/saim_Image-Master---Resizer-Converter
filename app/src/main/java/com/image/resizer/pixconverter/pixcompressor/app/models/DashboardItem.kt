package com.image.resizer.pixconverter.pixcompressor.app.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Represents a feature card shown on the Home/Dashboard screen.
 *
 * @param id Unique identifier for the item
 * @param titleRes String resource for the card title
 * @param subtitleRes String resource for the card subtitle
 * @param iconRes Drawable resource for the card icon
 * @param backgroundColorRes Color resource for icon background
 * @param destinationId Navigation destination ID
 */
@Parcelize
data class DashboardItem(
    val id: Int,
    val titleRes: Int,
    val subtitleRes: Int,
    val iconRes: Int,
    val backgroundColorRes: Int,
    val destinationId: Int
) : Parcelable
