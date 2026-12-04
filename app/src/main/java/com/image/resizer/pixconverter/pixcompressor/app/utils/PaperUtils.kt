package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.util.Log
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.constants.PaperKeys
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.models.SettingsModel
import io.paperdb.Paper

object PaperUtils {

    private const val TAG = "PaperUtils"
    private inline fun <reified T> safeRead(key: String, default: T): T {
        return try {
            Paper.book().read<T>(key, default) ?: default
        } catch (e: Exception) {
            Log.d(TAG, "safeRead[$key]: no data yet → using default (${e.message})")
            default
        }
    }

    private fun safeWrite(key: String, value: Any) {
        try {
            Paper.book().write(key, value)
        } catch (e: Exception) {
            Log.e(TAG, "safeWrite[$key] failed", e)
        }
    }

    fun addRecentFile(file: RecentFile) {
        try {
            val current = getRecentFiles().toMutableList()
            current.removeAll { it.uri == file.uri }
            current.add(0, file)
            val trimmed = current.take(PaperKeys.MAX_RECENT_FILES)
            safeWrite(PaperKeys.KEY_RECENT_FILES, ArrayList(trimmed))
            Log.d(TAG, "addRecentFile ✓ total=${trimmed.size} name=${file.name}")
        } catch (e: Exception) {
            Log.e(TAG, "addRecentFile failed", e)
        }
    }

    fun getRecentFiles(): List<RecentFile> {
        return try {
            val list = safeRead(PaperKeys.KEY_RECENT_FILES, ArrayList<RecentFile>())
            Log.d(TAG, "getRecentFiles ✓ count=${list.size}")
            list
        } catch (e: Exception) {
            Log.d(TAG, "getRecentFiles: no data yet (${e.message})")
            emptyList()
        }
    }

    fun removeRecentFile(file: RecentFile) {
        try {
            val current = getRecentFiles().toMutableList()
            current.removeAll { it.id == file.id }
            safeWrite(PaperKeys.KEY_RECENT_FILES, ArrayList(current))
        } catch (e: Exception) {
            Log.e(TAG, "removeRecentFile failed", e)
        }
    }

    fun clearRecentFiles() {
        safeWrite(PaperKeys.KEY_RECENT_FILES, ArrayList<RecentFile>())
    }

    fun incrementTotalCompressed() {
        safeWrite(
            PaperKeys.KEY_TOTAL_COMPRESSED,
            safeRead(PaperKeys.KEY_TOTAL_COMPRESSED, 0) + 1
        )
    }

    fun incrementTotalConverted() {
        safeWrite(
            PaperKeys.KEY_TOTAL_CONVERTED,
            safeRead(PaperKeys.KEY_TOTAL_CONVERTED, 0) + 1
        )
    }

    fun incrementTotalResized() {
        safeWrite(
            PaperKeys.KEY_TOTAL_RESIZED,
            safeRead(PaperKeys.KEY_TOTAL_RESIZED, 0) + 1
        )
    }

    fun addSavedSpace(bytes: Long) {
        safeWrite(
            PaperKeys.KEY_SAVED_SPACE,
            safeRead(PaperKeys.KEY_SAVED_SPACE, 0L) + bytes
        )
    }

    fun getTotalCompressed(): Int  = safeRead(PaperKeys.KEY_TOTAL_COMPRESSED, 0)
    fun getTotalConverted(): Int   = safeRead(PaperKeys.KEY_TOTAL_CONVERTED, 0)
    fun getTotalResized(): Int     = safeRead(PaperKeys.KEY_TOTAL_RESIZED, 0)
    fun getTotalSavedSpace(): Long = safeRead(PaperKeys.KEY_SAVED_SPACE, 0L)

    fun getSettings(): SettingsModel {
        return SettingsModel(
            theme = getTheme(),
            language = getLanguage(),
            saveLocation = getSaveLocation(),
            saveLocationUri = getSaveLocationUri(),
            compressionQuality = getCompressionQuality(),
            keepExifMetadata = getKeepExifMetadata(),
            notificationsEnabled = getNotificationsEnabled(),
            defaultFormat = getDefaultFormat(),
            filenamePrefix = getFilenamePrefix()
        )
    }

    fun saveSettings(s: SettingsModel) {
        saveTheme(s.theme)
        saveLanguage(s.language)
        saveSaveLocation(s.saveLocation)
        saveSaveLocationUri(s.saveLocationUri)
        saveCompressionQuality(s.compressionQuality)
        saveKeepExifMetadata(s.keepExifMetadata)
        saveNotificationsEnabled(s.notificationsEnabled)
        saveDefaultFormat(s.defaultFormat)
        saveFilenamePrefix(s.filenamePrefix)
    }

    fun getTheme(): String         = safeRead(PaperKeys.THEME, AppConstants.THEME_SYSTEM)
    fun saveTheme(v: String)       = safeWrite(PaperKeys.THEME, v)

    fun getLanguage(): String      = safeRead(PaperKeys.LANGUAGE, AppConstants.LANGUAGE_SYSTEM)
    fun saveLanguage(v: String)    = safeWrite(PaperKeys.LANGUAGE, v)

    fun getCompressionQuality(): Int   = safeRead(PaperKeys.COMPRESSION_QUALITY, AppConstants.QUALITY_DEFAULT)
    fun saveCompressionQuality(v: Int) = safeWrite(PaperKeys.COMPRESSION_QUALITY, v)

    fun getKeepExifMetadata(): Boolean    = safeRead(PaperKeys.KEEP_EXIF_METADATA, true)
    fun saveKeepExifMetadata(v: Boolean)  = safeWrite(PaperKeys.KEEP_EXIF_METADATA, v)

    fun getNotificationsEnabled(): Boolean   = safeRead(PaperKeys.NOTIFICATIONS_ENABLED, true)
    fun saveNotificationsEnabled(v: Boolean) = safeWrite(PaperKeys.NOTIFICATIONS_ENABLED, v)

    fun getSaveLocation(): String      = safeRead(PaperKeys.SAVE_LOCATION, "")
    fun saveSaveLocation(v: String)    = safeWrite(PaperKeys.SAVE_LOCATION, v)

    fun getSaveLocationUri(): String   = safeRead(PaperKeys.SAVE_LOCATION_URI, "")
    fun saveSaveLocationUri(v: String) = safeWrite(PaperKeys.SAVE_LOCATION_URI, v)

    fun getDefaultFormat(): String     = safeRead(PaperKeys.DEFAULT_FORMAT, AppConstants.DEFAULT_OUTPUT_FORMAT)
    fun saveDefaultFormat(v: String)   = safeWrite(PaperKeys.DEFAULT_FORMAT, v)

    fun getFilenamePrefix(): String    = safeRead(PaperKeys.FILENAME_PREFIX, AppConstants.DEFAULT_FILENAME_PREFIX)
    fun saveFilenamePrefix(v: String)  = safeWrite(PaperKeys.FILENAME_PREFIX, v)

    fun isPrivacyAccepted(): Boolean      = safeRead(PaperKeys.PRIVACY_ACCEPTED, false)
    fun setPrivacyAccepted(v: Boolean)    = safeWrite(PaperKeys.PRIVACY_ACCEPTED, v)

    fun isOnboardingCompleted(): Boolean  = safeRead(PaperKeys.ONBOARDING_COMPLETED, false)
    fun saveOnboardingCompleted(v: Boolean) = safeWrite(PaperKeys.ONBOARDING_COMPLETED, v)

    fun resetAllData() {
        try {
            Paper.book().destroy()
            Log.d(TAG, "resetAllData ✓")
        } catch (e: Exception) {
            Log.e(TAG, "resetAllData failed", e)
        }
    }
}
