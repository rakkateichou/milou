package com.santiifm.milou.data.service

import androidx.room.Room
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.QueueEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The caches the app clears when it starts (MilouApplication.clearStaleCache), against the saved queue in the real
 * `download_queue` table. `http_data` went whenever nothing was queued or running, so the part a stopped or failed
 * download keeps for Retry was gone after a restart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StaleCacheTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MilouDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    @After
    fun close() = db.close()

    private suspend fun saved(vararg states: String) = states.forEachIndexed { i, state ->
        db.libraryDao().putQueue(QueueEntity("psvita", "Game $i (USA).pkg", i.toLong(), state))
    }

    @Test
    fun `a stopped or failed download's part stays for Retry, and so does a queued one's`() = runTest {
        saved(DownloadQueue.STOPPED, DownloadQueue.FAILED)
        assertEquals("the torrent cache goes, as before", listOf("extraction_temp", "torrent_data"), StaleCache.dirs(db.libraryDao()))

        saved(DownloadQueue.STOPPED, DownloadQueue.QUEUED)
        assertEquals(listOf("extraction_temp"), StaleCache.dirs(db.libraryDao()))
    }

    @Test
    fun `with an empty queue the HTTP parts still stay, for restoreQueue to prune`() = runTest {
        assertEquals(listOf("extraction_temp", "torrent_data"), StaleCache.dirs(db.libraryDao()))
    }
}
