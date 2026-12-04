package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.FileRepository
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeStats(
    val totalProcessed: Int = 0,
    val totalSavedBytes: Long = 0L
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val fileRepo = FileRepository()

    private val _recentFiles = MutableStateFlow<List<RecentFile>>(emptyList())
    val recentFiles: StateFlow<List<RecentFile>> = _recentFiles.asStateFlow()

    private val _savedFilesCount = MutableStateFlow(0)
    val savedFilesCount: StateFlow<Int> = _savedFilesCount.asStateFlow()

    private val _homeStats = MutableStateFlow(HomeStats())
    val homeStats: StateFlow<HomeStats> = _homeStats.asStateFlow()

    init { refresh() }

    fun refresh() {
        loadRecentFiles()
        loadSavedFilesCount()
        loadStats()
    }

    private fun loadSavedFilesCount() {
        viewModelScope.launch {
            runCatching {
                fileRepo.getSavedFiles(getApplication()).size
            }.onSuccess { count ->
                _savedFilesCount.value = count
            }
        }
    }

    private fun loadRecentFiles() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { PaperUtils.getRecentFiles() }
            }.onSuccess { files ->
                _recentFiles.value = files
            }.onFailure {
                _recentFiles.value = emptyList()
            }
        }
    }

    private fun loadStats() {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val processed = PaperUtils.getTotalCompressed() +
                        PaperUtils.getTotalConverted() +
                        PaperUtils.getTotalResized()
                    val savedBytes = PaperUtils.getTotalSavedSpace()
                    HomeStats(totalProcessed = processed, totalSavedBytes = savedBytes)
                }
            }.onSuccess { stats ->
                _homeStats.value = stats
            }
        }
    }

    fun deleteRecentFile(file: RecentFile) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { PaperUtils.removeRecentFile(file) }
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
