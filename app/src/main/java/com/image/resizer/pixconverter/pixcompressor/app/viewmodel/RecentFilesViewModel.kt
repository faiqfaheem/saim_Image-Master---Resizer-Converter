package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.FileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class RecentFilesViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = FileRepository()
    var isSavedFilesMode: Boolean = false

    sealed class UiState {
        object Idle : UiState()
        object Loading : UiState()
        data class Empty(val hasAnyFilesInHistory: Boolean = false) : UiState()
        data class Loaded(
            val files: List<RecentFile>,
            val totalCount: Int,
            val totalSavedBytes: Long
        ) : UiState()
        data class Error(val message: String) : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var allFiles: List<RecentFile> = emptyList()
    private var currentQuery: String = ""
    private var activeFilter: RecentFile.OperationType? = null
    private var sortBySizeFlag: Boolean = false

    fun loadFiles() {
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching {
                if (isSavedFilesMode) repo.getSavedFiles(getApplication())
                else repo.getRecentFiles()
            }
                .onSuccess { files ->
                    allFiles = files
                    applyFiltersAndPublish()
                }
                .onFailure { e ->
                    _uiState.value = UiState.Error(e.message ?: "Failed to load files")
                }
        }
    }

    fun search(query: String) {
        currentQuery = query
        applyFiltersAndPublish()
    }

    fun filterByType(type: RecentFile.OperationType?) {
        activeFilter = type
        applyFiltersAndPublish()
    }

    fun sortByDate(ascending: Boolean = false) {
        sortBySizeFlag = false
        applyFiltersAndPublish(ascending)
    }

    fun sortBySize(ascending: Boolean = false) {
        sortBySizeFlag = true
        applyFiltersAndPublish(ascending)
    }

    fun deleteFile(file: RecentFile) {
        viewModelScope.launch {
            if (isSavedFilesMode) {
                repo.deleteSavedFile(getApplication(), file)
            } else {
                repo.removeRecentFile(file)
            }
            allFiles = allFiles.filter { it.id != file.id }
            applyFiltersAndPublish()
        }
    }

    fun deleteFilesByIds(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val targets = allFiles.filter { it.id in ids }
            targets.forEach { file ->
                if (isSavedFilesMode) repo.deleteSavedFile(getApplication(), file)
                else repo.removeRecentFile(file)
            }
            allFiles = allFiles.filter { it.id !in ids }
            applyFiltersAndPublish()
        }
    }

    fun clearAll() {
        if (isSavedFilesMode) return
        viewModelScope.launch {
            repo.clearRecentFiles()
            allFiles = emptyList()
            currentQuery = ""
            activeFilter = null
            _uiState.value = UiState.Empty(hasAnyFilesInHistory = false)
        }
    }

    private fun applyFiltersAndPublish(ascending: Boolean = false) {
        var list = allFiles
        activeFilter?.let { type ->
            list = list.filter { it.operationType == type }
        }
        if (currentQuery.isNotBlank()) {
            list = list.filter {
                it.name.contains(currentQuery, ignoreCase = true) ||
                    it.operationLabel.contains(currentQuery, ignoreCase = true)
            }
        }
        list = if (sortBySizeFlag) {
            if (ascending) list.sortedBy { it.processedSize }
            else list.sortedByDescending { it.processedSize }
        } else {
            if (ascending) list.sortedBy { it.dateProcessed }
            else list.sortedByDescending { it.dateProcessed }
        }
        if (list.isEmpty()) {
            _uiState.value = UiState.Empty(hasAnyFilesInHistory = allFiles.isNotEmpty())
        } else {
            val totalBytes = if (isSavedFilesMode) {
                allFiles.sumOf { it.processedSize }
            } else {
                allFiles.sumOf { it.savedBytes }
            }
            _uiState.value = UiState.Loaded(
                files = list,
                totalCount = allFiles.size,
                totalSavedBytes = totalBytes
            )
        }
    }
}
