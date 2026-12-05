package com.santiifm.milou.ui.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.santiifm.milou.R
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.splitBars
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.ui.screens.browse.flagLabels
import com.santiifm.milou.ui.screens.browse.subtitle
import com.santiifm.milou.util.FileSizeFormat

/*
 * Milou r: the companion's pages (see CompanionScreen.kt for what may and may not be used here). Plain taps only
 * navigate; whatever starts or stops a download is a HoldButton.
 */

// Browse

@Composable
internal fun BrowsePanel(ui: CompanionUi, actions: CompanionActions, cover: CoverSlot) {
    val game = ui.game
    if (game == null) {
        NothingSelected(ui.queue.filter(::needsAttention), actions)
    } else {
        BrowseGame(game, ui.queue.filter { needsAttention(it) && it.fileName != game.file.fileName }, actions, cover)
    }
}

@Composable
private fun NothingSelected(downloads: List<DownloadItemModel>, actions: CompanionActions) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
    ) {
        Icon(
            painterResource(R.drawable.ic_gamepad),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Move the D-pad over a game on top — it shows here",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (downloads.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            DownloadStrip(downloads, maxRows = 3, onMore = actions::openDownloads)
        }
    }
}

@Composable
private fun BrowseGame(game: CompanionGame, downloads: List<DownloadItemModel>, actions: CompanionActions, cover: CoverSlot) {
    val open = { actions.openDetails(game.file.id) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The Thor's bottom screen is about 538 dp wide; a narrower presentation display stacks the cover on top.
        val narrow = maxWidth < 480.dp
        Column(Modifier.fillMaxSize()) {
            if (narrow) {
                GameCover(game, cover, open, Modifier.fillMaxWidth().height(140.dp))
                Spacer(Modifier.height(10.dp))
                GameInfo(game, open, Modifier.fillMaxWidth().weight(1f))
            } else {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    GameCover(game, cover, open, Modifier.size(width = 160.dp, height = 200.dp))
                    Spacer(Modifier.width(14.dp))
                    GameInfo(game, open, Modifier.weight(1f).fillMaxHeight())
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(56.dp)) {
                val action = game.action
                // A new game under the D-pad on top, or its download moving on, cancels a hold in progress.
                key(game.file.id, action) {
                    HoldButton(
                        label = action.label,
                        onHeld = { actions.act(game.file, action) },
                        enabled = action != GameAction.BUSY,
                        icon = iconFor(action),
                        modifier = Modifier.weight(1.4f).fillMaxHeight(),
                    )
                }
                FilledTonalButton(
                    onClick = open,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { Text("Details ›", style = MaterialTheme.typography.titleSmall) }
            }
            if (downloads.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                DownloadStrip(downloads, maxRows = 2, onMore = actions::openDownloads)
            }
        }
    }
}

@Composable
private fun GameCover(game: CompanionGame, cover: CoverSlot, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        cover(game.file, game.facts.label, false, Modifier.fillMaxSize())
        StatusBadge(game.facts.inLibrary, game.download, Modifier.align(Alignment.TopEnd).padding(6.dp))
        val busy = game.download?.takeIf { isActive(it.status) }
        if (busy != null) {
            LinearProgressIndicator(
                progress = { busy.progress },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameInfo(game: CompanionGame, onOpen: () -> Unit, modifier: Modifier) {
    val file = game.file
    val facts = game.facts
    Column(modifier.clipToBounds()) {
        Text(
            file.displayTitle.ifEmpty { file.name },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable(onClick = onOpen),
        )
        // When everything else runs to two lines as well (a busy game, two more downloads below), the full name
        // gives up its second line first, rather than the last line being cut off at the bottom.
        Text(
            file.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            maxLines = 2,
        ) {
            factsOf(file, facts.label).forEach { Fact(it) }
        }
        Spacer(Modifier.height(8.dp))
        StatusText(game.status, MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        facts.targetHint?.let {
            Text(
                "Installs to: $it",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (facts.otherVersions > 0) {
            Text(
                "+${facts.otherVersions} other ${if (facts.otherVersions == 1) "version" else "versions"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onOpen),
            )
        }
    }
}

/** The fact chips of a game's page: console, regions, languages, size, type, disc, flags. */
private fun factsOf(file: DownloadableFileEntity, label: String): List<String> = buildList {
    if (label.isNotBlank()) add(label)
    splitBars(file.regions).takeIf { it.isNotEmpty() }?.let { add(it.joinToString(", ")) }
    splitBars(file.languages).takeIf { it.isNotEmpty() }?.let { add(it.joinToString(", ")) }
    if (file.fileSize > 0) add(FileSizeFormat.format(file.fileSize))
    file.fileExtension.trimStart('.').uppercase().takeIf { it.isNotEmpty() }?.let { add(it) }
    if (file.disc > 0) add("Disc ${file.disc}")
    addAll(flagLabels(file))
}

@Composable
private fun Fact(text: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** The badge on a cover, as the result cards on top have it. */
@Composable
private fun StatusBadge(inLibrary: Boolean, download: DownloadItemModel?, modifier: Modifier) {
    val status = download?.status
    val colors = MaterialTheme.colorScheme
    val (text, color) = when {
        status == DownloadStatus.FAILED -> "Failed" to colors.error
        status == DownloadStatus.DOWNLOADING -> "${((download.progress) * 100).toInt()}%" to colors.secondary
        status == DownloadStatus.UNZIPPING || status == DownloadStatus.COPYING -> "Installing" to colors.secondary
        inLibrary || status == DownloadStatus.COMPLETED -> "✓ In library" to colors.primary
        else -> return
    }
    Surface(color = color, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = colors.surface,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

// Details

@Composable
internal fun DetailsPanel(ui: CompanionUi, actions: CompanionActions, cover: CoverSlot) {
    val details = ui.details
    val game = details?.game
    when {
        details == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        game == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "This entry is no longer in the catalog.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> Column(Modifier.fillMaxSize()) {
            ThisGame(game, actions, cover)
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(40.dp)) {
                SegmentedButton(
                    selected = details.tab == DetailsTab.VERSIONS,
                    onClick = { actions.showTab(details.id, DetailsTab.VERSIONS) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    label = { Text("Versions (${details.versions.size})") },
                )
                SegmentedButton(
                    selected = details.tab == DetailsTab.QUEUE,
                    onClick = { actions.showTab(details.id, DetailsTab.QUEUE) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    label = { Text("Queue (${details.queue.size})") },
                )
            }
            Spacer(Modifier.height(8.dp))
            when (details.tab) {
                DetailsTab.VERSIONS -> RememberedList(details.id, DetailsTab.VERSIONS, details.versionsStart, actions) { state ->
                    if (details.versions.isEmpty()) EmptyList("No other versions in the catalog.")
                    else LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                        items(details.versions, key = { it.file.id }) { VersionRow(it, actions) }
                    }
                }
                DetailsTab.QUEUE -> RememberedList(details.id, DetailsTab.QUEUE, details.queueStart, actions) { state ->
                    if (details.queue.isEmpty()) EmptyList("Nothing else in the queue.")
                    else LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                        items(details.queue, key = { it.fileName }) { QueueRow(it, actions) }
                    }
                }
            }
        }
    }
}

/** A list that starts where it was left, through Hide and back (the position is kept in the view model). */
@Composable
private fun RememberedList(
    id: Long,
    tab: DetailsTab,
    start: Int,
    actions: CompanionActions,
    content: @Composable (LazyListState) -> Unit,
) {
    val state = remember(id, tab) { LazyListState(firstVisibleItemIndex = start) }
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }.collect { actions.listScrolled(id, tab, it) }
    }
    content(state)
}

/** The game whose page is open on top: cover, title, state and its one hold button. */
@Composable
private fun ThisGame(game: CompanionGame, actions: CompanionActions, cover: CoverSlot) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().height(72.dp),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            cover(game.file, game.facts.label, true, Modifier.size(width = 48.dp, height = 60.dp).clip(RoundedCornerShape(6.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    game.file.displayTitle.ifEmpty { game.file.name },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusText(game.status, MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.width(8.dp))
            val action = game.action
            // Another version opened on top, or the download moving on, cancels a hold in progress.
            key(game.file.id, action) {
                HoldIconButton(
                    icon = iconFor(action),
                    contentDescription = action.label,
                    onHeld = { actions.act(game.file, action) },
                    enabled = action != GameAction.BUSY,
                )
            }
        }
    }
}

@Composable
private fun VersionRow(version: CompanionVersion, actions: CompanionActions) {
    val file = version.file
    Surface(
        onClick = { actions.openDetails(file.id) },
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().height(60.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle(file) + flagLabels(file).joinToString("") { " · $it" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                val download = version.download
                when {
                    download != null && isActive(download.status) -> Text(
                        "${(download.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = busyColor(),
                    )
                    version.row.inLibrary && (download == null || download.status == DownloadStatus.COMPLETED) -> Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = "In your library",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    else -> {
                        val action = version.action
                        HoldIconButton(iconFor(action), action.label, onHeld = { actions.act(file, action) })
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(item: DownloadItemModel, actions: CompanionActions) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().height(64.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(item.status)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                StatusText(queueStatusLine(item), MaterialTheme.typography.labelSmall)
            }
            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                when (item.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING ->
                        HoldIconButton(R.drawable.ic_stop, "Hold to stop", onHeld = { actions.stop(item.fileName) })
                    DownloadStatus.FAILED, DownloadStatus.STOPPED ->
                        HoldIconButton(R.drawable.ic_retry, "Hold to retry", onHeld = { actions.retry(item.fileName) })
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun EmptyList(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Downloads

@Composable
internal fun DownloadsPanel(ui: CompanionUi, actions: CompanionActions) {
    val totals = ui.totals
    Column(Modifier.fillMaxSize()) {
        if (ui.queue.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "Nothing downloading.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(80.dp)) {
                StatTile("Speed", formatSpeed(totals.speed), Modifier.weight(1f))
                StatTile("Active", "${totals.active}", Modifier.weight(1f))
                StatTile("ETA", formatEta(totals.etaSeconds), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (totals.totalBytes > 0) "${FileSizeFormat.format(totals.doneBytes)} of ${FileSizeFormat.format(totals.totalBytes)}"
                    else "Nothing active",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "Done ${totals.done} · Failed ${totals.failed} · Stopped ${totals.stopped}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (totals.totalBytes > 0) totals.doneBytes.toFloat() / totals.totalBytes else 0f },
                modifier = Modifier.fillMaxWidth().height(6.dp),
            )
            Spacer(Modifier.height(8.dp))
            ui.queue.filter(::needsAttention).take(3).forEach { StripRow(it) }
            Spacer(Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            if (totals.failed > 0) {
                HoldButton(
                    label = "Hold to retry failed (${totals.failed})",
                    onHeld = actions::retryFailed,
                    icon = R.drawable.ic_retry,
                    modifier = Modifier.height(44.dp).widthIn(max = 280.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                storageLine(ui.freeBytes, ui.limitKbs, ui.concurrent),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxHeight(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = if (value.length > 7) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

// Sources, Settings, About

@Composable
internal fun IdlePanel(ui: CompanionUi) {
    val rescan = ui.rescan
    if (rescan == null && ui.queue.none(::needsAttention)) {
        QuietCard()
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (rescan != null) {
            Text(rescan, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
        }
        ui.queue.take(5).forEach { StripRow(it) }
    }
}

@Composable
private fun QuietCard() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painterResource(R.drawable.milou),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    modifier = Modifier.size(width = 96.dp, height = 72.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Milou r — browse on top; the game under the D-pad shows here.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// Shared

/** Up to [maxRows] downloads; with more, the last row says how many more and opens the Downloads page. */
@Composable
private fun DownloadStrip(items: List<DownloadItemModel>, maxRows: Int, onMore: () -> Unit) {
    val shown = if (items.size <= maxRows) items else items.take(maxRows - 1)
    Column(Modifier.fillMaxWidth()) {
        shown.forEach { StripRow(it) }
        if (items.size > shown.size) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onMore),
            ) {
                Text(
                    "+${items.size - shown.size} more · Downloads ›",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    }
}

/** One download in a line: dot, name, bar, "62% · 3.1 MB/s". */
@Composable
private fun StripRow(item: DownloadItemModel) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(36.dp)) {
        StatusDot(item.status)
        Spacer(Modifier.width(8.dp))
        Text(
            item.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        if (isActive(item.status)) {
            LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.width(64.dp).height(4.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            shortStatus(item),
            style = MaterialTheme.typography.labelMedium,
            color = toneColor(queueStatusLine(item).tone),
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusDot(status: DownloadStatus) {
    val color = when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING, DownloadStatus.COPYING -> MaterialTheme.colorScheme.secondary
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadStatus.STOPPED -> MaterialTheme.colorScheme.outline
        DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.primary
    }
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
}

/** A [StatusLine]: the text, its detail shortened in the middle, and a bar while busy. */
@Composable
private fun StatusText(line: StatusLine, style: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(line.text, style = style, color = toneColor(line.tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
        line.detail?.let {
            Text(
                " · $it",
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
    line.progress?.let { progress ->
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp))
    }
}

@Composable
private fun toneColor(tone: StatusTone): Color = when (tone) {
    StatusTone.NORMAL -> MaterialTheme.colorScheme.onSurface
    StatusTone.BUSY -> busyColor()
    StatusTone.GOOD -> MaterialTheme.colorScheme.primary
    StatusTone.ERROR -> MaterialTheme.colorScheme.error
    StatusTone.MUTED -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Text for work in progress: the theme's teal, darker on a light surface, where it's too pale to read. */
@Composable
private fun busyColor(): Color {
    val secondary = MaterialTheme.colorScheme.secondary
    return if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) lerp(secondary, Color.Black, 0.35f) else secondary
}

private fun iconFor(action: GameAction): Int = when (action) {
    GameAction.CANCEL -> R.drawable.ic_stop
    GameAction.RETRY -> R.drawable.ic_retry
    else -> R.drawable.ic_download
}
