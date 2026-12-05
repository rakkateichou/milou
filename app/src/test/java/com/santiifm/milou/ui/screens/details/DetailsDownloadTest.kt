package com.santiifm.milou.ui.screens.details

import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What Details shows of a game's download and discs, now that a download waits QUEUED and twins are two downloads. */
class DetailsDownloadTest {
    private fun download(status: DownloadStatus) =
        DownloadItemModel("Snakes", "Snakes.zip", downloadSpeed = 0f, progress = 0f, fileSize = 9_700, status = status)

    @Test
    fun `a queued download reads as one at 0 percent, and keeps the buttons busy`() {
        val waiting = "Downloading 0% · ${"%.1f".format(0f)} MB/s"
        assertEquals(waiting, progressLine(download(DownloadStatus.DOWNLOADING)))
        assertEquals(waiting, progressLine(download(DownloadStatus.QUEUED)))
        assertEquals("Extracting…", progressLine(download(DownloadStatus.UNZIPPING)))
        assertEquals("Installing…", progressLine(download(DownloadStatus.COPYING)))
        for (status in listOf(DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.STOPPED)) {
            assertNull(status.name, progressLine(download(status)))
        }
    }

    private fun disc(n: Int, source: String, id: Long) = DownloadableFileEntity(
        id = id,
        name = "Final Fantasy VII (USA) (Disc $n)",
        fileName = "Final Fantasy VII (USA) (Disc $n).zip",
        consoleId = "playstation",
        downloadUrl = "",
        disc = n,
        contentType = source,
    )

    @Test
    fun `each disc is listed once, from the game's own source when it has the disc`() {
        val disc1 = disc(1, "GAME", 1)
        val disc1Ra = disc(1, "RETROACHIEVEMENTS", 2)
        val disc2Ra = disc(2, "RETROACHIEVEMENTS", 3)
        val disc2 = disc(2, "GAME", 4)
        val disc3Ra = disc(3, "RETROACHIEVEMENTS", 5)
        val other = DownloadableFileEntity(id = 6, name = "Final Fantasy VIII (USA) (Disc 1)", fileName = "Final Fantasy VIII (USA) (Disc 1).zip", consoleId = "playstation", downloadUrl = "", disc = 1)
        val versions = listOf(disc3Ra, disc2Ra, disc1Ra, disc2, disc1, other)

        assertEquals(listOf(disc1, disc2, disc3Ra), discsOf(disc1, versions))
        assertEquals(listOf(disc1Ra, disc2Ra, disc3Ra), discsOf(disc2Ra, versions))
        assertEquals("not a multi-disc game", emptyList<DownloadableFileEntity>(), discsOf(other.copy(name = "Snakes", fileName = "Snakes.zip", disc = 0), versions))
    }
}
