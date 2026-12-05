package com.santiifm.milou.ui.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.santiifm.milou.core.naming.RomFlags
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.ui.theme.MilouTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.santiifm.milou.data.service.DownloadKey

/** The companion's pages at the size of the Thor's bottom screen, with fake actions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w538dp-h468dp-land")
class CompanionContentTest {
    @get:Rule
    val rule = createComposeRule()

    private class FakeActions : CompanionActions {
        val opened = mutableListOf<Long>()
        val acted = mutableListOf<Pair<Long, GameAction>>()
        val tabs = mutableListOf<DetailsTab>()
        var downloadsOpened = 0
        var hidden = 0
        override fun openDetails(id: Long) { opened += id }
        override fun openDownloads() { downloadsOpened++ }
        override fun hide() { hidden++ }
        override fun act(file: DownloadableFileEntity, action: GameAction) { acted += file.id to action }
        val stopped = mutableListOf<DownloadKey>()
        override fun stop(key: DownloadKey) { stopped += key }
        override fun retry(key: DownloadKey) = Unit
        override fun retryFailed() = Unit
        override fun showTab(detailsId: Long, tab: DetailsTab) { tabs += tab }
        override fun listScrolled(detailsId: Long, tab: DetailsTab, firstVisible: Int) = Unit
    }

    private val actions = FakeActions()
    private val cover: CoverSlot = { _, _, _, modifier -> Box(modifier.background(Color.Gray)) }

    private fun file(id: Long, name: String, title: String = "Snakes") = DownloadableFileEntity(
        id = id, name = name, fileName = "$name.zip", consoleId = "gba", downloadUrl = "", fileSize = 10_000,
        fileExtension = ".zip", title = title, displayTitle = title, regions = "|World|",
    )

    private val snakes = GameFacts(
        file(5, "Snakes (World) (Aftermarket)"), "GBA", inLibrary = false,
        targetHint = "ROMs/gba/ — zip kept as is (emulators read it)", otherVersions = 3, loaded = true,
    )

    private fun show(ui: CompanionUi) = rule.setContent { MilouTheme { CompanionContent(ui, actions, cover) } }

    @Test
    fun `Browse shows the game under the D-pad, and Details is a plain tap`() {
        show(CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(snakes, null)))
        rule.onNodeWithText("Snakes").assertIsDisplayed()
        rule.onNodeWithText("Hold to download & install").assertIsDisplayed()
        rule.onNodeWithText("Installs to: ROMs/gba/ — zip kept as is (emulators read it)").assertIsDisplayed()
        rule.onNodeWithText("+3 other versions").assertIsDisplayed()
        rule.onNodeWithText(BROWSE_LEGEND).assertIsDisplayed()

        rule.onNodeWithText("Details ›").performClick()
        rule.waitForIdle()
        assertEquals(listOf(5L), actions.opened)
        assertTrue("a tap never downloads", actions.acted.isEmpty())
    }

    @Test
    fun `the main button needs a hold`() {
        show(CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(snakes, null)))
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Hold to download & install").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithText("Hold to download & install").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertTrue("a tap never downloads", actions.acted.isEmpty())
        rule.onNodeWithText("Keep holding").assertIsDisplayed()

        rule.onNodeWithText("Keep holding").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        rule.onNodeWithText("Keep holding").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf(5L to GameAction.DOWNLOAD), actions.acted)
    }

    private fun downloading(game: GameFacts) =
        DownloadItemModel(game.file.name, game.file.fileName, 3.4f, 0.62f, 10_000, 6_200, DownloadStatus.DOWNLOADING)

    /** Holds [label] for 700 ms, and at 300 ms the page changes to [then] under the thumb. */
    private fun holdWhileChanging(first: CompanionUi, then: CompanionUi, label: String, byDescription: Boolean = false) {
        var ui by mutableStateOf(first)
        rule.setContent { MilouTheme { CompanionContent(ui, actions, cover) } }
        rule.mainClock.autoAdvance = false
        val button = if (byDescription) rule.onNodeWithContentDescription(label) else rule.onNodeWithText(label)
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        ui = then
        rule.mainClock.advanceTimeBy(400)
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
    }

    @Test
    fun `a hold on one game never acts on the next one the D-pad moves to`() {
        val worms = GameFacts(file(6, "Worms (World)", title = "Worms"), "GBA", inLibrary = false, loaded = true)
        holdWhileChanging(
            CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(snakes, downloading(snakes))),
            CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(worms, downloading(worms))),
            "Hold to stop",
        )
        assertTrue("neither game is stopped", actions.acted.isEmpty())
    }

    @Test
    fun `a hold to stop is cancelled when the download finishes under the thumb`() {
        val done = downloading(snakes).copy(status = DownloadStatus.COMPLETED, progress = 1f)
        holdWhileChanging(
            CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(snakes, downloading(snakes))),
            CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(snakes, done)),
            "Hold to stop",
        )
        assertTrue("no download again", actions.acted.isEmpty())
    }

    @Test
    fun `a hold on a game's page is cancelled when its download moves on`() {
        fun page(download: DownloadItemModel) = CompanionUi(
            page = CompanionPage.DETAILS,
            details = CompanionDetails(5, CompanionGame(snakes, download), emptyList(), emptyList(), DetailsTab.QUEUE),
        )
        holdWhileChanging(
            page(downloading(snakes)),
            page(downloading(snakes).copy(status = DownloadStatus.FAILED)),
            "Hold to stop",
            byDescription = true,
        )
        assertTrue("no retry", actions.acted.isEmpty())
    }

    @Test
    fun `a download in progress shows on the game`() {
        val download = DownloadItemModel("Snakes (World) (Aftermarket)", snakes.file.fileName, 3.4f, 0.62f, 10_000, 6_200, DownloadStatus.DOWNLOADING)
        show(CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(snakes, download), queue = listOf(download)))
        rule.onNodeWithText("Hold to stop").assertIsDisplayed()
        rule.onNodeWithText("62%").assertIsDisplayed() // the cover's badge
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w538dp-h444dp-land") // the Thor's bottom screen, less the system's strip under it
    fun `a busy game with every line full still shows its last line above the buttons`() {
        val long = GameFacts(
            DownloadableFileEntity(
                id = 9,
                name = "Legend of the Mystical Ninja Starring Goemon - Fushigi no Karakuri Jishin " +
                    "(Japan, Europe, Australia) (En,Fr,De,Es,It,Nl,Sv,Da) (Disc 2) (Rev 2) (Beta) (Unl)",
                fileName = "goemon.zip", consoleId = "gba", downloadUrl = "", fileSize = 10_000, fileExtension = ".zip",
                displayTitle = "Legend of the Mystical Ninja Starring Goemon - Fushigi no Karakuri Jishin",
                regions = "|Japan|Europe|Australia|", languages = "|En|Fr|De|Es|It|Nl|Sv|Da|", disc = 2,
                flags = RomFlags.BETA or RomFlags.UNLICENSED or RomFlags.ALT or RomFlags.RERELEASE,
            ),
            "Game Boy Advance", inLibrary = false, targetHint = "ROMs/gba/ — zip kept as is (emulators read it)",
            otherVersions = 4, loaded = true,
        )
        val others = listOf(
            DownloadItemModel("Worms (World)", "Worms.zip", 1.2f, 0.3f, 10_000, 3_000, DownloadStatus.DOWNLOADING),
            DownloadItemModel("Mice (World)", "Mice.zip", 0f, 0f, 10_000, 0, DownloadStatus.FAILED),
            DownloadItemModel("Owls (World)", "Owls.zip", 0f, 0f, 10_000, 0, DownloadStatus.FAILED),
        )
        show(CompanionUi(page = CompanionPage.BROWSE, game = CompanionGame(long, downloading(long)), queue = others))

        val title = rule.onNodeWithText(long.file.displayTitle).getUnclippedBoundsInRoot()
        val oneLine = rule.onNodeWithText("Installs to: ${long.targetHint}").getUnclippedBoundsInRoot()
        val last = rule.onNodeWithText("+4 other versions").getUnclippedBoundsInRoot()
        val buttons = rule.onNodeWithText("Details ›").getUnclippedBoundsInRoot()
        assertTrue("the title keeps its two lines", title.height > oneLine.height * 3)
        assertEquals("+4 other versions isn't cut", oneLine.height, last.height)
        assertTrue("…and it ends above the buttons", last.bottom <= buttons.top - 10.dp)
    }

    @Test
    fun `nothing selected`() {
        show(CompanionUi(page = CompanionPage.BROWSE))
        rule.onNodeWithText("Move the D-pad over a game on top — it shows here").assertIsDisplayed()
        rule.onNodeWithText("Hide").performClick()
        rule.waitForIdle()
        assertEquals(1, actions.hidden)
    }

    @Test
    fun `Details lists the other versions, and a tap opens one`() {
        val versions = listOf(
            file(6, "Snakes (USA)"), file(7, "Snakes (Europe) (Rev 1)"), file(8, "Snakes (Japan)"),
        ).map { CompanionVersion(BrowseRow(it, inLibrary = it.id == 8L), null) }
        val details = CompanionDetails(
            id = 5, game = CompanionGame(snakes, null), versions = versions, queue = emptyList(), tab = DetailsTab.VERSIONS,
        )
        show(CompanionUi(page = CompanionPage.DETAILS, legend = legendFor(CompanionPage.DETAILS, false, false), details = details))
        rule.onNodeWithText("Game").assertIsDisplayed()
        rule.onNodeWithText("Versions (3)").assertIsDisplayed()
        rule.onNodeWithText("Queue (0)").assertIsDisplayed()

        rule.onNodeWithText("Snakes (Europe) (Rev 1)").performClick()
        rule.waitForIdle()
        assertEquals(listOf(7L), actions.opened)

        rule.onNodeWithText("Queue (0)").performClick()
        rule.waitForIdle()
        assertEquals(listOf(DetailsTab.QUEUE), actions.tabs)
        assertTrue(actions.acted.isEmpty())
    }

    @Test
    fun `a game no longer in the catalog`() {
        show(CompanionUi(page = CompanionPage.DETAILS, details = CompanionDetails(9, null, emptyList(), emptyList(), DetailsTab.QUEUE)))
        rule.onNodeWithText("This entry is no longer in the catalog.").assertIsDisplayed()
    }

    @Test
    fun `Downloads with nothing moving has no ETA`() {
        val stalled = DownloadItemModel("Snakes", "Snakes.zip", 0f, 0.1f, 10_000, 1_000, DownloadStatus.DOWNLOADING)
        val failed = DownloadItemModel("Worms", "Worms.zip", 0f, 0f, 10_000, 0, DownloadStatus.FAILED)
        val list = listOf(stalled, failed)
        show(CompanionUi(page = CompanionPage.DOWNLOADS, totals = downloadTotals(list), queue = queueOrder(list), freeBytes = 112L shl 30))
        rule.onNodeWithText("—").assertIsDisplayed()
        rule.onNodeWithText("Hold to retry failed (1)").assertIsDisplayed()
        rule.onNodeWithText("Free 112.0 GB · Limit none · 3 at a time").assertIsDisplayed()
        rule.onNodeWithText("Done 0 · Failed 1 · Stopped 0").assertIsDisplayed()
    }

    @Test
    fun `downloads that only wait their turn keep the pill and the page's totals`() {
        // Between two downloads of a queue, or in the 1 s before each starts, everything is QUEUED.
        val queued = DownloadItemModel(
            "Tetris (World)", "Tetris (World).zip", 0f, 0f, 1L shl 20, 0, DownloadStatus.QUEUED, queuePosition = 1,
        )
        val list = listOf(queued)
        show(CompanionUi(page = CompanionPage.DOWNLOADS, totals = downloadTotals(list), queue = queueOrder(list), freeBytes = 112L shl 30))
        rule.onNodeWithText("↓1 · 0.0 MB/s").assertIsDisplayed()
        rule.onNodeWithText("0 B of 1 MB").assertIsDisplayed()
        rule.onNodeWithText("Nothing active").assertDoesNotExist()
    }

    @Test
    fun `a queued download in a game page's queue is stopped with a hold, by its own key`() {
        val queued = DownloadItemModel(
            "Tetris (World)", "Tetris (World).zip", 0f, 0f, 10_000, 0, DownloadStatus.QUEUED,
            consoleId = "gameboy_color", queuePosition = 1,
        )
        show(
            CompanionUi(
                page = CompanionPage.DETAILS,
                details = CompanionDetails(5, CompanionGame(snakes, null), emptyList(), queueOrder(listOf(queued)), DetailsTab.QUEUE),
            )
        )
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Hold to stop").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf(DownloadKey("gameboy_color", "Tetris (World).zip", "GAME")), actions.stopped)
    }

    @Test
    fun `Downloads with nothing at all`() {
        show(CompanionUi(page = CompanionPage.DOWNLOADS))
        rule.onNodeWithText("Nothing downloading.").assertIsDisplayed()
    }

    @Test
    fun `other pages show a quiet card`() {
        show(CompanionUi(page = CompanionPage.SETTINGS))
        rule.onNodeWithText("Milou r — browse on top; the game under the D-pad shows here.").assertIsDisplayed()
    }

    @Test
    fun `a rescan shows in the header and on the page`() {
        show(CompanionUi(page = CompanionPage.SOURCES, rescan = "Scraping GBA…"))
        assertEquals(2, rule.onAllNodesWithText("Scraping GBA…").fetchSemanticsNodes().size)
    }

    private companion object {
        const val BROWSE_LEGEND = "A open · X filters · Y search · L1/R1 console · Select sort"
    }
}
