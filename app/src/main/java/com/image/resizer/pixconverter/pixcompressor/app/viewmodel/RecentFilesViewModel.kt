package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat.startActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.repository.FileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class RecentFilesViewModel : ViewModel() {

    private val repo = FileRepository()

    sealed class UiState {
        object Idle    : UiState()
        object Loading : UiState()
        object Empty   : UiState()
        data class Loaded(val files: List<RecentFile>) : UiState()
        data class Error(val message: String)          : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private var allFiles: List<RecentFile> = emptyList()

    init { loadFiles() }

    fun loadFiles() {
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            runCatching { repo.getRecentFiles() }
                .onSuccess { files ->
                    allFiles = files
                    publish(files)
                }
                .onFailure { e ->
                    _uiState.value = UiState.Error(e.message ?: "Failed to load files")
                }
        }
    }

    fun search(query: String) {
        viewModelScope.launch {
            _searchQuery.value = query
            val result = if (query.isBlank()) allFiles
            else repo.searchRecentFiles(query)
            publish(result)
        }
    }

    fun sortByDate(ascending: Boolean = false) {
        viewModelScope.launch {
            publish(repo.sortRecentByDate(ascending))
        }
    }

    fun sortBySize(ascending: Boolean = false) {
        viewModelScope.launch {
            publish(repo.sortRecentBySize(ascending))
        }
    }

    fun deleteFile(file: RecentFile) {
        viewModelScope.launch {
            repo.removeRecentFile(file)
            allFiles = allFiles.filter { it.id != file.id }
            val query = _searchQuery.value
            val result = if (query.isBlank()) allFiles
            else allFiles.filter {
                it.name.contains(query, ignoreCase = true) ||
                        it.operationType.name.contains(query, ignoreCase = true)
            }
            publish(result)
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            repo.clearRecentFiles()
            allFiles = emptyList()
            _searchQuery.value = ""
            _uiState.value = UiState.Empty
        }
    }

    private fun publish(files: List<RecentFile>) {
        _uiState.value = if (files.isEmpty()) UiState.Empty else UiState.Loaded(files)
    }
}