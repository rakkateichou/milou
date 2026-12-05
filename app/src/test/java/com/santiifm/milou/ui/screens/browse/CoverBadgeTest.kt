package com.santiifm.milou.ui.screens.browse

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.ui.theme.MilouTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The badge on a cover (the result cards on top, the companion's cover) reads in both of the app's themes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoverBadgeTest {
    @get:Rule
    val rule = createComposeRule()

    private fun schemes(): Map<String, ColorScheme> {
        val schemes = HashMap<String, ColorScheme>()
        rule.setContent {
            MilouTheme(darkTheme = false) { schemes["light"] = MaterialTheme.colorScheme }
            MilouTheme(darkTheme = true) { schemes["dark"] = MaterialTheme.colorScheme }
        }
        rule.waitForIdle()
        return schemes
    }

    private fun download(status: DownloadStatus) = DownloadItemModel("Snakes", "Snakes.zip", 3.4f, 0.62f, 10_000, 6_200, status)

    @Test
    fun `every badge is readable, in the light theme too`() {
        val badges = listOf(
            false to download(DownloadStatus.DOWNLOADING),
            false to download(DownloadStatus.UNZIPPING),
            false to download(DownloadStatus.COPYING),
            false to download(DownloadStatus.FAILED),
            false to download(DownloadStatus.COMPLETED),
            true to null,
        )
        for ((theme, colors) in schemes()) {
            for ((inLibrary, download) in badges) {
                val badge = coverBadge(inLibrary, download, colors)!!
                val ratio = contrast(badge.content, badge.container)
                assertTrue("\"${badge.text}\" in the $theme theme: $ratio:1", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun `what the badges say`() {
        val colors = schemes().getValue("light")
        assertEquals("62%", coverBadge(false, download(DownloadStatus.DOWNLOADING), colors)?.text)
        // A queued download waits at 0 %, and its card says so as it did before it had its own status.
        assertEquals("0%", coverBadge(true, download(DownloadStatus.QUEUED).copy(progress = 0f), colors)?.text)
        assertEquals("Installing", coverBadge(true, download(DownloadStatus.COPYING), colors)?.text)
        assertEquals("Failed", coverBadge(true, download(DownloadStatus.FAILED), colors)?.text)
        assertEquals("✓ In library", coverBadge(true, null, colors)?.text)
        assertNull(coverBadge(false, null, colors))
        assertNull(coverBadge(false, download(DownloadStatus.STOPPED), colors))
    }
}
