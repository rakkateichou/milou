package com.santiifm.milou

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.santiifm.milou.core.covers.CoverCache
import com.santiifm.milou.core.covers.CoverHttp
import com.santiifm.milou.data.local.dao.LibraryDao
import dagger.hilt.android.HiltAndroidApp
import okio.Path.Companion.toOkioPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.sf.sevenzipjbinding.SevenZip
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class MilouApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var libraryDao: LibraryDao
    
    @Inject
    lateinit var versionCheckerService: com.santiifm.milou.data.service.VersionCheckerService
    
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    override fun onCreate() {
        super.onCreate()

        createNotificationChannel()

        applicationScope.launch {
            clearStaleCache()
            CoverCache.removeLegacy(cacheDir)

            // Load the native 7-zip library (blocking — must run on IO thread)
            try {
                SevenZip.initSevenZipFromPlatformJAR()
                Log.d("MilouApplication", "7-Zip native library loaded")
            } catch (e: Exception) {
                Log.e("MilouApplication", "Failed to load 7-Zip native library: ${e.message}")
            }
        }

        // Check for updates on app startup
        applicationScope.launch {
            versionCheckerService.checkForUpdates(this@MilouApplication)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active download progress"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /**
     * Deletes cache directories left over from downloads that were interrupted before
     * they could finish copying to the user's storage and clean up after themselves.
     * Safe to run at startup because no downloads are active yet.
     */
    private suspend fun clearStaleCache() {
        // Milou r: keep partial downloads while the queue still has unfinished ones, so they resume.
        val pending = try { libraryDao.pendingQueue().isNotEmpty() } catch (e: Exception) { false }
        val dirs = if (pending) listOf("extraction_temp") else listOf("extraction_temp", "torrent_data", "http_data")
        dirs.forEach { dir ->
            val cacheDir = File(cacheDir, dir)
            if (cacheDir.exists()) {
                cacheDir.deleteRecursively()
                Log.d("MilouApplication", "Cleared stale cache: $dir")
            }
        }
    }

    /** Milou r: box art, cached on disk so the grid works offline once seen. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { CoverHttp.client() })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(CoverCache.directory(context.cacheDir).toOkioPath())
                    .maxSizeBytes(400L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "download_channel"
    }
}