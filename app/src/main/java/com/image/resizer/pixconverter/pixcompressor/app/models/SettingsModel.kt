package com.image.resizer.pixconverter.pixcompressor.app.models

import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

data class SettingsModel(
    val theme: String = AppConstants.THEME_SYSTEM,
    val language: String = AppConstants.LANGUAGE_SYSTEM,
    val saveLocation: String = "",
    val saveLocationUri: String = "",
    val compressionQuality: Int = AppConstants.QUALITY_DEFAULT,
    val keepExifMetadata: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val defaultFormat: String = AppConstants.DEFAULT_OUTPUT_FORMAT,
    val filenamePrefix: String = AppConstants.DEFAULT_FILENAME_PREFIX
)
