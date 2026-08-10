package com.image.resizer.pixconverter.pixcompressor.app.managers

import com.image.resizer.pixconverter.pixcompressor.app.utils.ThemeUtils

/**
 * Manager for theme changes. Delegates to ThemeUtils.
 */
object ThemeManager {
    fun applyTheme(theme: String) = ThemeUtils.applyTheme(theme)
}
