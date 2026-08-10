package com.image.resizer.pixconverter.pixcompressor.app.repository

import com.image.resizer.pixconverter.pixcompressor.app.managers.ThemeManager
import com.image.resizer.pixconverter.pixcompressor.app.models.SettingsModel
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Repository for all settings persistence operations.
 */
class SettingsRepository {

    suspend fun getSettings(): SettingsModel = withContext(Dispatchers.IO) {
        PaperUtils.getSettings()
    }

    suspend fun saveSettings(settings: SettingsModel) = withContext(Dispatchers.IO) {
        PaperUtils.saveSettings(settings)
        ThemeManager.applyTheme(settings.theme)
    }

    suspend fun getTheme(): String = withContext(Dispatchers.IO) { PaperUtils.getTheme() }
    suspend fun saveTheme(theme: String) = withContext(Dispatchers.IO) {
        PaperUtils.saveTheme(theme)
        ThemeManager.applyTheme(theme)
    }

    suspend fun getLanguage(): String = withContext(Dispatchers.IO) { PaperUtils.getLanguage() }
    suspend fun saveLanguage(lang: String) = withContext(Dispatchers.IO) { PaperUtils.saveLanguage(lang) }

    suspend fun getCompressionQuality(): Int = withContext(Dispatchers.IO) { PaperUtils.getCompressionQuality() }
    suspend fun saveCompressionQuality(q: Int) = withContext(Dispatchers.IO) { PaperUtils.saveCompressionQuality(q) }

    suspend fun getKeepExif(): Boolean = withContext(Dispatchers.IO) { PaperUtils.getKeepExifMetadata() }
    suspend fun saveKeepExif(keep: Boolean) = withContext(Dispatchers.IO) { PaperUtils.saveKeepExifMetadata(keep) }

    suspend fun getNotificationsEnabled(): Boolean = withContext(Dispatchers.IO) { PaperUtils.getNotificationsEnabled() }
    suspend fun saveNotificationsEnabled(enabled: Boolean) = withContext(Dispatchers.IO) { PaperUtils.saveNotificationsEnabled(enabled) }

    suspend fun getSaveLocation(): String = withContext(Dispatchers.IO) { PaperUtils.getSaveLocation() }
    suspend fun saveSaveLocation(uri: String) = withContext(Dispatchers.IO) { PaperUtils.saveSaveLocation(uri) }

    suspend fun isPrivacyAccepted(): Boolean = withContext(Dispatchers.IO) { PaperUtils.isPrivacyAccepted() }
    suspend fun setPrivacyAccepted(accepted: Boolean) = withContext(Dispatchers.IO) { PaperUtils.setPrivacyAccepted(accepted) }

    suspend fun isOnboardingCompleted(): Boolean = withContext(Dispatchers.IO) { PaperUtils.isOnboardingCompleted() }
    suspend fun setOnboardingCompleted(done: Boolean) = withContext(Dispatchers.IO) { PaperUtils.saveOnboardingCompleted(done) }

    suspend fun resetAppData() = withContext(Dispatchers.IO) { PaperUtils.resetAllData() }

    suspend fun exportSettings(): String = withContext(Dispatchers.IO) {
        val s = PaperUtils.getSettings()
        """{"theme":"${s.theme}","language":"${s.language}","quality":${s.compressionQuality},"keepExif":${s.keepExifMetadata},"notifications":${s.notificationsEnabled}}"""
    }
}
