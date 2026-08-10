package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Utility for applying app-wide theme changes.
 */
object ThemeUtils {

    /**
     * Applies the given theme string to the AppCompatDelegate.
     */
    fun applyTheme(theme: String) {
        val mode = when (theme) {
            AppConstants.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppConstants.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    /**
     * Returns true if the current config is in night mode.
     */
    fun isDarkMode(config: Configuration): Boolean =
        (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
