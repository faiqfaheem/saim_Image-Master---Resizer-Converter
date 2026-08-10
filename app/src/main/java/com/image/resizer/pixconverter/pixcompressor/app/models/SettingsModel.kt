package com.image.resizer.pixconverter.pixcompressor.app.models

import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Application settings model. Stored and retrieved via PaperDB.
 */
data class SettingsModel(
    val theme: String = AppConstants.THEME_SYSTEM,
    val language: String = AppConstants.LANGUAGE_SYSTEM,
    val saveLocation: String = "",
    val compressionQuality: Int = AppConstants.QUALITY_DEFAULT,
    val keepExifMetadata: Boolean = true,
    val notificationsEnabled: Boolean = true
)
