package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.models.SettingsModel
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val _settings = MutableStateFlow<SettingsModel?>(null)
    val settings: StateFlow<SettingsModel?> = _settings.asStateFlow()

    private val _cacheSize = MutableStateFlow("0 B")
    val cacheSize: StateFlow<String> = _cacheSize.asStateFlow()

    private val _savedSpaceLabel = MutableStateFlow("0 B")
    val savedSpaceLabel: StateFlow<String> = _savedSpaceLabel.asStateFlow()

    private val _processedCount = MutableStateFlow(0)
    val processedCount: StateFlow<Int> = _processedCount.asStateFlow()

    private val _recentCount = MutableStateFlow(0)
    val recentCount: StateFlow<Int> = _recentCount.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        loadSettings()
        loadCacheSize()
        loadStats()
    }

    private fun loadSettings() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { PaperUtils.getSettings() }
            }.onSuccess { _settings.value = it }
        }
    }

    private fun loadStats() {
        viewModelScope.launch {
            val (saved, count, recent) = withContext(Dispatchers.IO) {
                val savedBytes = PaperUtils.getTotalSavedSpace()
                val recentListSize = PaperUtils.getRecentFiles().size
                val totalOps = PaperUtils.getTotalCompressed() +
                    PaperUtils.getTotalConverted() +
                    PaperUtils.getTotalResized()
                Triple(FileUtils.formatSize(savedBytes), maxOf(totalOps, recentListSize), recentListSize)
            }
            _savedSpaceLabel.value = saved
            _processedCount.value = count
            _recentCount.value = recent
        }
    }

    private fun loadCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                val context = getApplication<Application>()
                val bytes = context.cacheDir.walkBottomUp()
                    .filter { it.isFile }
                    .sumOf { it.length() }
                FileUtils.formatSize(bytes)
            }
            _cacheSize.value = size
        }
    }

    fun saveThemeSync(theme: String) {
        // Persist synchronously BEFORE AppCompatDelegate.setDefaultNightMode() triggers Activity recreate!
        runCatching { PaperUtils.saveTheme(theme) }
        _settings.value = (_settings.value ?: PaperUtils.getSettings()).copy(theme = theme)
    }

    fun saveTheme(theme: String) {
        saveThemeSync(theme)
    }

    fun saveQuality(quality: Int) {
        val q = quality.coerceIn(10, 100)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveCompressionQuality(q) }
            }
            _settings.value = _settings.value?.copy(compressionQuality = q)
        }
    }

    fun saveDefaultFormat(format: String) {
        val fmt = format.trim().uppercase()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveDefaultFormat(fmt) }
            }
            _settings.value = _settings.value?.copy(defaultFormat = fmt)
        }
    }

    fun saveFilenamePrefix(rawPrefix: String) {
        val clean = rawPrefix.trim()
            .replace(Regex("[^A-Za-z0-9_\\-]"), "")
            .take(20)
            .ifBlank { AppConstants.DEFAULT_FILENAME_PREFIX }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveFilenamePrefix(clean) }
            }
            _settings.value = _settings.value?.copy(filenamePrefix = clean)
        }
    }

    fun saveKeepExif(keep: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveKeepExifMetadata(keep) }
            }
            _settings.value = _settings.value?.copy(keepExifMetadata = keep)
        }
    }

    fun saveNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveNotificationsEnabled(enabled) }
            }
            if (enabled) {
                com.image.resizer.pixconverter.pixcompressor.app.notifications.DailyNotificationHelper
                    .scheduleDailyReminder(getApplication())
            } else {
                com.image.resizer.pixconverter.pixcompressor.app.notifications.DailyNotificationHelper
                    .cancelDailyReminder(getApplication())
            }
            _settings.value = _settings.value?.copy(notificationsEnabled = enabled)
        }
    }

    fun saveSaveLocation(treeUriString: String, displayPath: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    PaperUtils.saveSaveLocationUri(treeUriString)
                    PaperUtils.saveSaveLocation(displayPath)
                }
            }
            _settings.value = _settings.value?.copy(
                saveLocationUri = treeUriString,
                saveLocation = displayPath
            )
        }
    }

    fun resetSaveLocation() {
        saveSaveLocation("", "")
    }

    fun clearRecentHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.clearRecentFiles() }
            }
            loadStats()
        }
    }

    fun clearCache(context: Context) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // Only delete children so cacheDir root folder stays intact!
                context.cacheDir.listFiles()?.forEach { child ->
                    runCatching { child.deleteRecursively() }
                }
            }
            loadCacheSize()
        }
    }

    fun resetAllData(onComplete: (() -> Unit)? = null) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val wasOnboarded = PaperUtils.isOnboardingCompleted()
                    val wasPrivacyAccepted = PaperUtils.isPrivacyAccepted()
                    PaperUtils.resetAllData()
                    if (wasOnboarded) PaperUtils.saveOnboardingCompleted(true)
                    if (wasPrivacyAccepted) PaperUtils.setPrivacyAccepted(true)
                }
            }
            refresh()
            onComplete?.invoke()
        }
    }
}
