package com.santiifm.milou.ui.companion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.ui.screens.browse.CoverImage
import kotlinx.coroutines.delay

/*
 * Milou r: the second-screen companion's content.
 *
 * It runs in a Presentation window on another display, so LocalContext here is that window's context, not the
 * activity. Never call hiltViewModel or viewModel here (they look for the activity and throw), never treat the
 * context as an activity, and open nothing new: no dialogs, popups, menus, tooltips or sheets (new windows on the
 * bottom screen, focusable ones), no text fields, no activities or links (they'd start on the bottom screen and take
 * the focus from the top). The view model comes in as a parameter. CompanionWindowRulesTest checks this.
 */

/** Box art for a game: `CoverImage` in the app, a stand-in in tests (it needs Hilt). [compact]: a thumbnail. */
typealias CoverSlot = @Composable (file: DownloadableFileEntity, label: String, compact: Boolean, modifier: Modifier) -> Unit

private val AppCover: CoverSlot = { file, label, compact, modifier -> CoverImage(file, label, modifier, compact = compact) }

/** The companion, fed by [vm]. */
@Composable
fun CompanionScreen(vm: CompanionViewModel) {
    val ui by vm.ui.collectAsState()
    CompanionContent(ui, vm)
}

/** The whole bottom screen: a header with the page and the downloads, the page's panel, and the key legend. */
@Composable
fun CompanionContent(ui: CompanionUi, actions: CompanionActions, cover: CoverSlot = AppCover) {
    var tooShort by remember { mutableIntStateOf(0) }
    var keepHolding by remember { mutableStateOf(false) }
    LaunchedEffect(tooShort) {
        if (tooShort == 0) return@LaunchedEffect
        keepHolding = true
        delay(KEEP_HOLDING_MS)
        keepHolding = false
    }
    val onTooShort: () -> Unit = remember { { tooShort++ } }
    // Drawn under the system's strip at the bottom too; the content stays clear of it.
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalKeepHolding provides onTooShort) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Header(ui, actions)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
                    when (ui.page) {
                        CompanionPage.BROWSE -> BrowsePanel(ui, actions, cover)
                        CompanionPage.DETAILS -> DetailsPanel(ui, actions, cover)
                        CompanionPage.DOWNLOADS -> DownloadsPanel(ui, actions)
                        else -> IdlePanel(ui)
                    }
                }
                Legend(if (keepHolding) "Keep holding to confirm" else ui.legend, highlight = keepHolding)
            }
        }
    }
}

@Composable
private fun Header(ui: CompanionUi, actions: CompanionActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(40.dp).padding(start = 16.dp, end = 4.dp),
    ) {
        Text(ui.page.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val rescan = ui.rescan
        if (rescan != null) {
            Spacer(Modifier.width(12.dp))
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                rescan,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        DownloadsPill(ui.totals, onClick = actions::openDownloads)
        TextButton(
            onClick = actions::hide,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.height(40.dp),
        ) { Text("Hide") }
    }
}

/**
 * "↓2 · 4.1 MB/s · 1 failed", only while something runs, waits or failed (the number counts the waiting ones too, as
 * before they had their own status). Opens the Downloads page on top.
 */
@Composable
private fun DownloadsPill(totals: DownloadTotals, onClick: () -> Unit) {
    val busy = totals.active + totals.queued
    if (busy == 0 && totals.failed == 0) return
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.padding(start = 8.dp),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy > 0) {
                Text("↓$busy · ${formatSpeed(totals.speed)}", style = MaterialTheme.typography.labelMedium)
            }
            if (totals.failed > 0) {
                Text(
                    (if (busy > 0) " · " else "") + "${totals.failed} failed",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun Legend(text: String, highlight: Boolean) {
    Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
