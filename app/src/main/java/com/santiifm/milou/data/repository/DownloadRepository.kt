package com.santiifm.milou.data.repository

import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.service.DownloadKey
import kotlinx.coroutines.flow.StateFlow

interface DownloadRepository {
    val downloads: StateFlow<List<DownloadItemModel>>
    suspend fun getDownloads(): List<DownloadItemModel>
    suspend fun startDownload(file: DownloadableFileEntity)
    suspend fun cancelDownload(key: DownloadKey)
    suspend fun retryDownload(key: DownloadKey)
    suspend fun deleteDownload(key: DownloadKey, deleteFile: Boolean = false)
}
