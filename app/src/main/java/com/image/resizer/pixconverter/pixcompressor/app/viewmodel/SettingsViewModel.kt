package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    private val _cacheSize = MutableStateFlow("0 KB")
    val cacheSize: StateFlow<String> = _cacheSize.asStateFlow()

    init {
        loadSettings()
        loadCacheSize()
    }
    private fun loadSettings() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { PaperUtils.getSettings() }
            }.onSuccess { _settings.value = it }
        }
    }

    private fun loadCacheSize() {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                val context = getApplication<Application>()
                val cacheDir = context.cacheDir
                val bytes = cacheDir.walkBottomUp()
                    .filter { it.isFile }
                    .sumOf { it.length() }
                FileUtils.formatSize(bytes)
            }
            _cacheSize.value = size
        }
    }

    fun saveTheme(theme: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveTheme(theme) }
            }
            _settings.value = _settings.value?.copy(theme = theme)
        }
    }

    fun saveQuality(quality: Int) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.saveCompressionQuality(quality) }
            }
            _settings.value = _settings.value?.copy(compressionQuality = quality)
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

    fun clearCache(context: Context) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                context.cacheDir.walkBottomUp().forEach { it.delete() }
            }
            _cacheSize.value = "0 KB"
        }
    }

    fun resetAllData() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { PaperUtils.resetAllData() }
            }
            loadSettings()
        }
    }
}