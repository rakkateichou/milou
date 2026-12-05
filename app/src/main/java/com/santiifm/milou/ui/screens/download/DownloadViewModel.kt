package com.santiifm.milou.ui.screens.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.data.repository.DownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val repository: DownloadRepository
) : ViewModel() {

    val downloads: StateFlow<List<DownloadItemModel>> = repository.downloads
    
    private val _showDeleteConfirmation = MutableStateFlow<DownloadKey?>(null)
    val showDeleteConfirmation: StateFlow<DownloadKey?> = _showDeleteConfirmation.asStateFlow()

    fun cancelDownload(key: DownloadKey) {
        viewModelScope.launch {
            repository.cancelDownload(key)
        }
    }

    fun retryDownload(key: DownloadKey) {
        viewModelScope.launch { 
            repository.retryDownload(key) 
        }
    }

    fun deleteDownload(key: DownloadKey, deleteFile: Boolean = false) {
        viewModelScope.launch { 
            repository.deleteDownload(key, deleteFile) 
        }
    }
    
    fun deleteDownloadWithConfirmation(key: DownloadKey, isCompleted: Boolean) {
        if (isCompleted) {
            _showDeleteConfirmation.value = key
        } else {
            deleteDownload(key, deleteFile = false)
        }
    }
    
    fun confirmDeleteKeepFile(key: DownloadKey) {
        _showDeleteConfirmation.value = null
        deleteDownload(key, deleteFile = false)
    }
    
    fun confirmDeleteRemoveFile(key: DownloadKey) {
        _showDeleteConfirmation.value = null
        deleteDownload(key, deleteFile = true)
    }
    
    fun cancelDeleteConfirmation() {
        _showDeleteConfirmation.value = null
    }
}
