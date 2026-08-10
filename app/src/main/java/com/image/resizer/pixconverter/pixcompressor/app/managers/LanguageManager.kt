package com.image.resizer.pixconverter.pixcompressor.app.managers

import android.content.Context
import android.content.res.Configuration
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import java.util.Locale

/**
 * Manager for runtime locale changes.
 */
object LanguageManager {

    /**
     * Applies the given language code to the application context.
     * Use "system" to follow the device locale.
     */
    fun applyLanguage(context: Context, languageCode: String) {
        if (languageCode == AppConstants.LANGUAGE_SYSTEM || languageCode.isEmpty()) return

        val locale = Locale(languageCode)
        Locale.setDefault(locale)

        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        context.createConfigurationContext(config)
        @Suppress("DEPRECATION")
        context.resources.updateConfiguration(config, context.resources.displayMetrics)
    }

    /**
     * Wraps a context with the correct locale configuration.
     * Call from Activity.attachBaseContext().
     */
    fun wrapContext(context: Context, languageCode: String): Context {
        if (languageCode == AppConstants.LANGUAGE_SYSTEM || languageCode.isEmpty()) return context
        val locale = Locale(languageCode)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    /**
     * Returns the display name for a language code.
     */
    fun getLanguageDisplayName(code: String): String = when (code) {
        AppConstants.LANGUAGE_SYSTEM -> "System Default"
        "en" -> "English"
        "ar" -> "Arabic"
        "fr" -> "French"
        "de" -> "German"
        "es" -> "Spanish"
        "pt" -> "Portuguese"
        "tr" -> "Turkish"
        "hi" -> "Hindi"
        else -> code.uppercase()
    }
}
