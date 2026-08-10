package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val _recentFiles = MutableStateFlow<List<RecentFile>>(emptyList())
    val recentFiles: StateFlow<List<RecentFile>> = _recentFiles.asStateFlow()

    init { loadRecentFiles() }

    fun refresh() { loadRecentFiles() }

    private fun loadRecentFiles() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Main) { PaperUtils.getRecentFiles() }
            }.onSuccess { files ->
                _recentFiles.value = files
            }.onFailure {
                _recentFiles.value = emptyList()
            }
        }
    }

    fun deleteRecentFile(file: RecentFile) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Main) { PaperUtils.removeRecentFile(file) }
            }
            loadRecentFiles()
        }
    }

    fun shouldShowPrivacyDialog(): Boolean = runCatching {
        !PaperUtils.isPrivacyAccepted()
    }.getOrDefault(false)

    fun onPrivacyAccepted() = runCatching {
        PaperUtils.setPrivacyAccepted(true)
    }
}