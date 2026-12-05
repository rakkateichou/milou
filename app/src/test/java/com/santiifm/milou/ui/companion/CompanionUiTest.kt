package com.santiifm.milou.ui.companion

import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** How the companion's state is put together from the view model's inputs. */
class CompanionUiTest {
    private fun file(id: Long) = DownloadableFileEntity(id = id, name = "Game $id", fileName = "game$id.zip", consoleId = "gba", downloadUrl = "")
    private fun download(id: Long, status: DownloadStatus) =
        DownloadItemModel("Game $id", "game$id.zip", 0f, 0f, 0, 0, status, consoleId = "gba")

    private fun ui(
        page: CompanionPage = CompanionPage.DETAILS,
        downloads: List<DownloadItemModel> = emptyList(),
        browse: GameFacts? = null,
        details: DetailsFacts? = null,
        memory: DetailsMemory = DetailsMemory(),
    ) = companionUi(page, false, false, downloads, browse, details, memory, null, Float.POSITIVE_INFINITY, 3, null)

    @Test
    fun `games get their downloads`() {
        val running = download(5, DownloadStatus.DOWNLOADING)
        val u = ui(CompanionPage.BROWSE, listOf(running, download(6, DownloadStatus.FAILED)), browse = GameFacts(file(5), "GBA", false))
        assertSame(running, u.game!!.download)
        assertEquals(GameAction.CANCEL, u.game!!.action)
        assertEquals(1, u.totals.active)
        assertEquals(1, u.totals.failed)
    }

    @Test
    fun `a download of the same file name for another console or from another source isn't the game's`() {
        val gbc = download(5, DownloadStatus.DOWNLOADING).copy(consoleId = "gbc")
        val raTwin = download(5, DownloadStatus.FAILED).copy(source = "RETROACHIEVEMENTS")
        val u = ui(CompanionPage.BROWSE, listOf(gbc, raTwin), browse = GameFacts(file(5), "GBA", false))
        assertNull(u.game!!.download)
        assertEquals(GameAction.DOWNLOAD, u.game!!.action)

        val details = DetailsFacts(5, GameFacts(file(5), "GBA", false), versions = emptyList())
        assertEquals("both stay in its queue", 2, ui(downloads = listOf(gbc, raTwin), details = details).details!!.queue.size)
    }

    @Test
    fun `the Details queue leaves out the game's own download`() {
        val downloads = listOf(download(5, DownloadStatus.DOWNLOADING), download(6, DownloadStatus.FAILED))
        val details = DetailsFacts(5, GameFacts(file(5), "GBA", false), versions = listOf(BrowseRow(file(7), true)))
        val d = ui(downloads = downloads, details = details).details!!
        assertEquals(listOf("game6.zip"), d.queue.map { it.fileName })
        assertEquals(DownloadStatus.DOWNLOADING, d.game!!.download!!.status)
        assertEquals(2, ui(downloads = downloads, details = details).queue.size)
    }

    @Test
    fun `the Details tab defaults to Versions when there are some, and is kept per game`() {
        val withVersions = DetailsFacts(5, GameFacts(file(5), "GBA", false), versions = listOf(BrowseRow(file(7), false)))
        val without = DetailsFacts(8, GameFacts(file(8), "GBA", false), versions = emptyList())
        assertEquals(DetailsTab.VERSIONS, ui(details = withVersions).details!!.tab)
        assertEquals(DetailsTab.QUEUE, ui(details = without).details!!.tab)

        val memory = DetailsMemory(
            tabs = mapOf(5L to DetailsTab.QUEUE),
            starts = mapOf((5L to DetailsTab.VERSIONS) to 12, (8L to DetailsTab.QUEUE) to 3),
        )
        val d = ui(details = withVersions, memory = memory).details!!
        assertEquals(DetailsTab.QUEUE, d.tab)
        assertEquals(12, d.versionsStart)
        assertEquals("another game's place", 0, d.queueStart)
    }

    @Test
    fun `nothing loaded`() {
        val u = ui(CompanionPage.BROWSE)
        assertNull(u.game)
        assertNull(u.details)
        assertEquals(legendFor(CompanionPage.BROWSE, false, false), u.legend)
    }
}
