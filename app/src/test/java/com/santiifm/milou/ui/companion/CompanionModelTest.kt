package com.santiifm.milou.ui.companion

import android.view.Display
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.ui.screens.browse.SEARCH_HINT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionModelTest {
    // The Thor, read with dumpsys: display 0 (top) and display 4 (bottom, "Screen-2").
    private val secure = Display.FLAG_SECURE or Display.FLAG_SUPPORTS_PROTECTED_BUFFERS or FLAG_TRUSTED
    private val top = CandidateDisplay(0, secure, Display.STATE_ON)
    private val bottom = CandidateDisplay(4, secure or Display.FLAG_PRESENTATION, Display.STATE_ON)

    private fun item(
        name: String,
        status: DownloadStatus,
        speed: Float = 0f,
        size: Long = 0,
        done: Long = 0,
        progress: Float = 0f,
        message: String? = null,
    ) = DownloadItemModel(name, "$name.zip", speed, progress, size, done, status, message)

    @Test
    fun `the Thor's bottom screen is picked from the top one`() {
        assertEquals(4, pickCompanionDisplay(listOf(top, bottom), ownDisplayId = 0))
    }

    @Test
    fun `no companion on Milou's own display`() {
        assertNull(pickCompanionDisplay(listOf(top, bottom), ownDisplayId = 4))
    }

    @Test
    fun `a screen that is off is skipped`() {
        assertNull(pickCompanionDisplay(listOf(top, bottom.copy(state = Display.STATE_OFF)), ownDisplayId = 0))
        // Dozing or unknown still counts as there.
        assertEquals(4, pickCompanionDisplay(listOf(top, bottom.copy(state = Display.STATE_DOZE)), ownDisplayId = 0))
    }

    @Test
    fun `private, untrusted and non-presentation displays are skipped`() {
        assertNull(pickCompanionDisplay(listOf(top, bottom.copy(flags = bottom.flags or Display.FLAG_PRIVATE)), 0))
        // A Wi-Fi cast or an app's virtual display: no FLAG_TRUSTED.
        assertNull(pickCompanionDisplay(listOf(top, bottom.copy(flags = Display.FLAG_PRESENTATION)), 0))
        assertNull(pickCompanionDisplay(listOf(top, bottom.copy(flags = secure)), 0))
    }

    @Test
    fun `the lowest of several, none of none`() {
        val other = bottom.copy(id = 7)
        assertEquals(4, pickCompanionDisplay(listOf(other, top, bottom), 0))
        assertNull(pickCompanionDisplay(emptyList(), 0))
        assertNull(pickCompanionDisplay(listOf(top), 0))
    }

    @Test
    fun `pages by route`() {
        assertEquals(CompanionPage.BROWSE, pageOf(null))
        assertEquals(CompanionPage.BROWSE, pageOf("home"))
        assertEquals(CompanionPage.DETAILS, pageOf("details/{id}"))
        assertEquals(CompanionPage.DOWNLOADS, pageOf("downloads"))
        assertEquals(CompanionPage.SOURCES, pageOf("sources"))
        assertEquals(CompanionPage.SETTINGS, pageOf("settings"))
        assertEquals(CompanionPage.ABOUT, pageOf("contact"))
        assertEquals(CompanionPage.BROWSE, pageOf("something/new"))
        assertEquals("Game", CompanionPage.DETAILS.title)
    }

    @Test
    fun `the main button by state`() {
        assertEquals(GameAction.DOWNLOAD, gameAction(inLibrary = false, download = null))
        assertEquals(GameAction.DOWNLOAD_AGAIN, gameAction(inLibrary = true, download = null))
        assertEquals(GameAction.CANCEL, gameAction(false, item("a", DownloadStatus.DOWNLOADING)))
        assertEquals(GameAction.CANCEL, gameAction(false, item("a", DownloadStatus.UNZIPPING)))
        assertEquals(GameAction.BUSY, gameAction(false, item("a", DownloadStatus.COPYING)))
        assertEquals(GameAction.RETRY, gameAction(true, item("a", DownloadStatus.FAILED)))
        assertEquals(GameAction.RETRY, gameAction(false, item("a", DownloadStatus.STOPPED)))
        assertEquals(GameAction.DOWNLOAD_AGAIN, gameAction(false, item("a", DownloadStatus.COMPLETED)))
        assertEquals("Hold to download & install", GameAction.DOWNLOAD.label)
    }

    @Test
    fun `a hold only acts if the download is still in the state it was pressed for`() {
        assertTrue(stillApplies(GameAction.DOWNLOAD, null))
        assertFalse("started meanwhile", stillApplies(GameAction.DOWNLOAD, item("a", DownloadStatus.DOWNLOADING)))
        assertTrue(stillApplies(GameAction.DOWNLOAD_AGAIN, item("a", DownloadStatus.COMPLETED)))
        assertTrue(stillApplies(GameAction.CANCEL, item("a", DownloadStatus.UNZIPPING)))
        assertFalse("finished meanwhile: stopping it would mark it stopped", stillApplies(GameAction.CANCEL, item("a", DownloadStatus.COMPLETED)))
        assertTrue(stillApplies(GameAction.RETRY, item("a", DownloadStatus.STOPPED)))
        assertFalse(stillApplies(GameAction.RETRY, item("a", DownloadStatus.DOWNLOADING)))
        assertFalse(stillApplies(GameAction.BUSY, item("a", DownloadStatus.COPYING)))
    }

    @Test
    fun `the status line is worded as on the game's page`() {
        val mb = 1L shl 20
        assertEquals(
            StatusLine("Downloading 62% · 3.4 MB/s · 41 of 66 MB", tone = StatusTone.BUSY, progress = 0.62f),
            statusLine(item("a", DownloadStatus.DOWNLOADING, speed = 3.4f, size = 66 * mb, done = 41 * mb, progress = 0.62f), false, null, false),
        )
        assertEquals(
            "Downloading 5% · 0.0 MB/s",
            statusLine(item("a", DownloadStatus.DOWNLOADING, progress = 0.05f), false, null, false).text,
        )
        assertEquals("Extracting…", statusLine(item("a", DownloadStatus.UNZIPPING), false, null, false).text)
        assertEquals("Installing…", statusLine(item("a", DownloadStatus.COPYING), false, null, false).text)
        assertEquals(
            StatusLine("Failed: Not enough space", tone = StatusTone.ERROR),
            statusLine(item("a", DownloadStatus.FAILED, message = "Not enough space"), true, null, false),
        )
        assertEquals("Failed: unknown error", statusLine(item("a", DownloadStatus.FAILED), false, null, false).text)
        assertEquals("Stopped", statusLine(item("a", DownloadStatus.STOPPED), false, null, false).text)
        assertEquals(
            StatusLine("Installed: ROMs/gba/A.zip", tone = StatusTone.GOOD),
            statusLine(item("a", DownloadStatus.COMPLETED, message = "Installed: ROMs/gba/A.zip"), true, null, false),
        )
        assertEquals(
            StatusLine("✓ In your library", detail = "ROMs/gba/A.zip", tone = StatusTone.GOOD),
            statusLine(null, inLibrary = true, firstPath = "ROMs/gba/A.zip", addedOutside = false),
        )
        assertEquals(
            StatusLine("✓ In your library", detail = "Added outside Milou r", tone = StatusTone.GOOD),
            statusLine(null, inLibrary = true, firstPath = "ROMs/gba/A.zip", addedOutside = true),
        )
        assertEquals("✓ In your library", statusLine(null, true, null, false).text)
        assertEquals(StatusLine("Not in your library", tone = StatusTone.MUTED), statusLine(null, false, null, false))
        // A finished download without a message (the library was off): the library decides.
        assertEquals("Not in your library", statusLine(item("a", DownloadStatus.COMPLETED), false, null, false).text)
    }

    @Test
    fun `queue rows and strips`() {
        assertEquals("Done", queueStatusLine(item("a", DownloadStatus.COMPLETED)).text)
        assertEquals("Installed: x", queueStatusLine(item("a", DownloadStatus.COMPLETED, message = "Installed: x")).text)
        assertEquals("62% · 3.1 MB/s", shortStatus(item("a", DownloadStatus.DOWNLOADING, speed = 3.1f, progress = 0.62f)))
        assertEquals("Extracting 40%", shortStatus(item("a", DownloadStatus.UNZIPPING, progress = 0.4f)))
        assertEquals("Failed", shortStatus(item("a", DownloadStatus.FAILED)))
    }

    @Test
    fun `sizes side by side`() {
        assertEquals("41 of 66 MB", bytesOf(41L shl 20, 66L shl 20))
        assertEquals("820 KB of 1.2 GB", bytesOf(820L shl 10, (12L shl 30) / 10))
    }

    @Test
    fun `download totals`() {
        val mb = 1L shl 20
        val list = listOf(
            item("a", DownloadStatus.DOWNLOADING, speed = 2f, size = 100 * mb, done = 40 * mb),
            item("b", DownloadStatus.DOWNLOADING, speed = 1f, size = 50 * mb, done = 20 * mb),
            item("c", DownloadStatus.UNZIPPING, speed = 9f, size = 30 * mb),
            item("d", DownloadStatus.COPYING, size = 10 * mb),
            item("e", DownloadStatus.COMPLETED, speed = 5f, size = 999 * mb, done = 999 * mb),
            item("f", DownloadStatus.COMPLETED),
            item("g", DownloadStatus.FAILED, size = 7 * mb, done = 3 * mb),
            item("h", DownloadStatus.STOPPED, size = 8 * mb, done = 4 * mb),
            item("i", DownloadStatus.STOPPED),
        )
        val t = downloadTotals(list)
        assertEquals("only downloading items count for the speed", 3f, t.speed, 0.001f)
        assertEquals(4, t.active)
        assertEquals("downloaded bytes, plus whole files being extracted or copied", (40 + 20 + 30 + 10) * mb, t.doneBytes)
        assertEquals((100 + 50 + 30 + 10) * mb, t.totalBytes)
        assertEquals("90 MB left at 3 MB/s", 30L, t.etaSeconds)
        assertEquals(2, t.done)
        assertEquals(1, t.failed)
        assertEquals(2, t.stopped)

        assertNull("nothing moving: no ETA", downloadTotals(listOf(item("a", DownloadStatus.DOWNLOADING, size = mb))).etaSeconds)
        assertEquals(DownloadTotals(), downloadTotals(emptyList()))
    }

    @Test
    fun `eta wording`() {
        assertEquals("—", formatEta(null))
        assertEquals("45 s", formatEta(45))
        assertEquals("12 min", formatEta(12 * 60 + 10))
        assertEquals("2 h 05 min", formatEta(2 * 3600 + 5 * 60 + 20))
    }

    @Test
    fun `storage line`() {
        assertEquals("Free 112.0 GB · Limit none · 3 at a time", storageLine(112L shl 30, Float.POSITIVE_INFINITY, 3))
        assertEquals("Limit 500 KB/s · 1 at a time", storageLine(null, 500f, 1))
    }

    @Test
    fun `queue order`() {
        val list = listOf(
            item("done1", DownloadStatus.COMPLETED),
            item("stopped", DownloadStatus.STOPPED),
            item("failed", DownloadStatus.FAILED),
            item("copying", DownloadStatus.COPYING),
            item("done2", DownloadStatus.COMPLETED),
            item("downloading", DownloadStatus.DOWNLOADING),
        )
        assertEquals(
            listOf("copying", "downloading", "failed", "stopped", "done2", "done1"),
            queueOrder(list).map { it.name },
        )
        assertEquals(listOf("copying", "failed", "stopped"), queueOrder(list, exclude = DownloadKey("", "downloading.zip", "GAME"), max = 3).map { it.name })
        assertTrue(queueOrder(emptyList()).isEmpty())
    }

    @Test
    fun `a queued download reads as one waiting at 0 %, isn't counted as active, and lists after the active ones`() {
        val mb = 1L shl 20
        val queued = item("q", DownloadStatus.QUEUED, size = 66 * mb)
        // The wording it had when it waited as DOWNLOADING at 0 %: the old screens get no new text.
        assertEquals(StatusLine("Downloading 0% · 0.0 MB/s", tone = StatusTone.BUSY, progress = 0f), statusLine(queued, false, null, false))
        assertEquals("0% · 0.0 MB/s", shortStatus(queued))
        assertEquals("it can be stopped while it waits", GameAction.CANCEL, gameAction(false, queued))
        assertTrue(stillApplies(GameAction.CANCEL, queued))
        assertFalse(stillApplies(GameAction.DOWNLOAD, queued))
        assertTrue("listed with the running ones", needsAttention(queued))

        val list = listOf(
            item("second", DownloadStatus.QUEUED, size = 20 * mb).copy(queuePosition = 2),
            item("failed", DownloadStatus.FAILED, size = 7 * mb),
            item("next", DownloadStatus.QUEUED, size = 30 * mb).copy(queuePosition = 1),
            item("downloading", DownloadStatus.DOWNLOADING, speed = 1f, size = 10 * mb, done = 5 * mb),
        )
        assertEquals("the badge counts what runs", 1, activeCount(list))
        val totals = downloadTotals(list)
        assertEquals(1, totals.active)
        assertEquals(2, totals.queued)
        assertEquals("only what runs has a speed", 1f, totals.speed, 0.001f)
        // As when a waiting download was DOWNLOADING at 0 %: its bytes are in the page's "x of y", bar and ETA.
        assertEquals(5 * mb, totals.doneBytes)
        assertEquals((10 + 20 + 30) * mb, totals.totalBytes)
        assertEquals("55 MB left at 1 MB/s", 55L, totals.etaSeconds)
        assertEquals(listOf("downloading", "next", "second", "failed"), queueOrder(list).map { it.name })
    }

    @Test
    fun `the legend follows the focus on top`() {
        assertEquals(SEARCH_HINT, legendFor(CompanionPage.BROWSE, searchFocused = true, filtersOpen = false))
        assertTrue("the same way out as the search field's hint on top", "B results" in legendFor(CompanionPage.BROWSE, true, false))
        assertEquals("A open · X filters · Y search · L1/R1 console · Select sort", legendFor(CompanionPage.BROWSE, false, false))
        assertEquals("A toggle · B or X closes filters", legendFor(CompanionPage.BROWSE, false, true))
        assertEquals("A choose · B back to results", legendFor(CompanionPage.DETAILS, false, false))
        assertEquals("A choose · B back", legendFor(CompanionPage.DOWNLOADS, false, false))
    }
}
