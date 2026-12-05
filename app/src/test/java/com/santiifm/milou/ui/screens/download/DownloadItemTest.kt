package com.santiifm.milou.ui.screens.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.repository.DownloadRepository
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.ui.theme.MilouTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The old Downloads page has no words for a queued download: it shows it as it showed a download waiting for its
 * turn before QUEUED existed, at 0 % with a Stop button, and Stop stops that download, not a namesake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadItemTest {
    @get:Rule
    val rule = createComposeRule()

    private class Repository : DownloadRepository {
        val cancelled = mutableListOf<DownloadKey>()
        override val downloads: StateFlow<List<DownloadItemModel>> = MutableStateFlow(emptyList())
        override suspend fun getDownloads() = downloads.value
        override suspend fun startDownload(file: DownloadableFileEntity) = Unit
        override suspend fun cancelDownload(key: DownloadKey) {
            cancelled += key
        }
        override suspend fun retryDownload(key: DownloadKey) = Unit
        override suspend fun deleteDownload(key: DownloadKey, deleteFile: Boolean) = Unit
    }

    private fun item(status: DownloadStatus, queuePosition: Int = 0) = DownloadItemModel(
        name = "Tetris (World)", fileName = "Tetris (World).zip", downloadSpeed = 0f, progress = 0f, fileSize = 9_700,
        status = status, consoleId = "gameboy_color", source = "GAME", queuePosition = queuePosition,
    )

    /** What the item shows: its texts, its progress bars and its buttons. */
    private fun shown(): List<String> {
        val texts = rule.onAllNodesWithText("", substring = true).texts()
        val bars = rule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo(0f, 0f..1f))).fetchSemanticsNodes().size
        val buttons = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size
        return texts + "progress bars: $bars" + "buttons: $buttons"
    }

    private fun SemanticsNodeInteractionCollection.texts() = fetchSemanticsNodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

    @Test
    fun `a queued download looks like one waiting at 0 percent, and Stop stops it`() {
        val repository = Repository()
        val viewModel = DownloadViewModel(repository)
        var current by mutableStateOf(item(DownloadStatus.DOWNLOADING))
        rule.setContent { MilouTheme { DownloadItem(item = current, viewModel = viewModel) } }
        rule.waitForIdle()
        val waiting = shown()
        assertEquals(
            listOf("Tetris (World)", "0.00 MB/s", "0 B / 9.47 KB", "progress bars: 1", "buttons: 1"),
            waiting,
        )

        current = item(DownloadStatus.QUEUED, queuePosition = 2)
        rule.waitForIdle()
        assertEquals(waiting, shown())

        rule.onAllNodes(hasClickAction())[0].performClick()
        rule.waitForIdle()
        assertEquals(listOf(DownloadKey("gameboy_color", "Tetris (World).zip", "GAME")), repository.cancelled)
    }
}
