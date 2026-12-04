package com.image.resizer.pixconverter.pixcompressor.app.models

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

data class ToolItem(
    @DrawableRes val iconRes: Int,
    @StringRes val titleRes: Int,
    @StringRes val subTitleRes: Int,
    val navActionId: Int,
    @ColorRes val accentColorRes: Int,
    @ColorRes val iconBgColorRes: Int
)
