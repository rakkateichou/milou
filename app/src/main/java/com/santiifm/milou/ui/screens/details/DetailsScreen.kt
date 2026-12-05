package com.santiifm.milou.ui.screens.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.santiifm.milou.R
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.splitBars
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.ui.input.focusRing
import com.santiifm.milou.ui.input.rememberDialogStartFocus
import com.santiifm.milou.ui.navigation.NavRoutes
import com.santiifm.milou.ui.screens.browse.CoverImage
import com.santiifm.milou.ui.screens.browse.flagLabels
import com.santiifm.milou.ui.screens.browse.subtitle
import com.santiifm.milou.util.FileSizeFormat

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(
    navController: NavController,
    viewModel: DetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val file = state.file

    if (file == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (state.notFound) Text("This entry is no longer in the catalog.") else CircularProgressIndicator()
        }
        return
    }

    val download = downloads[DownloadKey.of(file)]
    val primaryFocus = remember { FocusRequester() }
    // With a D-pad, start on the main button (in touch mode buttons can't take focus: wait for a key press).
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(file.id, inputMode) {
        if (inputMode == InputMode.Keyboard) try { primaryFocus.requestFocus() } catch (_: Exception) {}
    }
    val label = state.platform?.shortName ?: state.consoleName
    var confirmRemove by remember { mutableStateOf(false) }
    val install = state.install
    // After a removal the Remove button is gone: with a D-pad, focus goes back to the main button.
    var wasInstalled by remember { mutableStateOf(install != null) }
    LaunchedEffect(install != null) {
        if (wasInstalled && install == null && inputMode == InputMode.Keyboard) {
            try { primaryFocus.requestFocus() } catch (_: Exception) {}
        }
        wasInstalled = install != null
    }
    if (confirmRemove && install != null) {
        val shownRoot = state.libraryRoot.substringBeforeLast('/') + "/"
        val paths = install.paths.lines().filter { it.isNotBlank() }.map { it.removePrefix(shownRoot) }
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove from library?") },
            text = {
                Column {
                    Text("Deletes what Milou r installed for this game:")
                    paths.take(6).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (paths.size > 6) Text("and ${paths.size - 6} more", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Saves and other files next to it stay.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmRemove = false; viewModel.uninstall() },
                    modifier = Modifier.focusRing(PillShape),
                ) { Text("Remove") }
            },
            dismissButton = {
                // With a D-pad, start on Cancel so A doesn't remove anything by accident; right goes to Remove.
                val cancelFocus = rememberDialogStartFocus(inputMode == InputMode.Keyboard)
                TextButton(
                    onClick = { confirmRemove = false },
                    modifier = Modifier.focusRequester(cancelFocus).focusRing(PillShape),
                ) { Text("Cancel") }
            },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 560.dp
        val coverWidth = maxWidth * 0.32f
        Row(Modifier.fillMaxSize().padding(16.dp)) {
            if (wide) {
                CoverImage(
                    file, label,
                    modifier = Modifier.width(coverWidth).aspectRatio(0.8f).clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(20.dp))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (!wide) {
                    CoverImage(file, label, modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.height(12.dp))
                }
                Text(file.displayTitle.ifEmpty { file.name }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(file.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Fact(state.consoleName)
                    splitBars(file.regions).takeIf { it.isNotEmpty() }?.let { Fact(it.joinToString(", ")) }
                    splitBars(file.languages).takeIf { it.isNotEmpty() }?.let { Fact(it.joinToString(", ")) }
                    Fact(FileSizeFormat.format(file.fileSize))
                    Fact(file.fileExtension.trimStart('.').uppercase())
                    if (file.disc > 0) Fact("Disc ${file.disc}")
                    flagLabels(file).forEach { Fact(it) }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))

                // Library status
                if (state.inLibrary.isNotEmpty()) {
                    Text("✓ In your library", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    state.inLibrary.take(4).forEach {
                        Text(it.path.substringAfter(state.libraryRoot.substringBeforeLast('/') + "/"), style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.install == null) {
                        Text(
                            "Added outside Milou r.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Text("Not in your library", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Installs to: ${state.targetHint}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))

                // Download state and actions
                if (download != null) {
                    when (download.status) {
                        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING, DownloadStatus.COPYING -> {
                            Text(
                                when (download.status) {
                                    // A queued download shows as one at 0 %, as before it had its own status.
                                    DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> "Downloading ${(download.progress * 100).toInt()}% · ${"%.1f".format(download.downloadSpeed)} MB/s"
                                    DownloadStatus.UNZIPPING -> "Extracting…"
                                    else -> "Installing…"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                            LinearProgressIndicator(progress = { download.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                        }
                        DownloadStatus.FAILED -> Text("Failed: ${download.message ?: "unknown error"}", color = MaterialTheme.colorScheme.error)
                        DownloadStatus.COMPLETED -> download.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                        else -> {}
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val busy = download?.status == DownloadStatus.QUEUED || download?.status == DownloadStatus.DOWNLOADING ||
                        download?.status == DownloadStatus.UNZIPPING || download?.status == DownloadStatus.COPYING
                    // While busy the buttons look disabled and do nothing, but stay enabled: a disabled button
                    // drops the D-pad focus, which lands in the navigation rail and stays there after the download.
                    val dimmed = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    Button(
                        onClick = { if (!busy) viewModel.download() },
                        colors = if (busy) ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            contentColor = dimmed,
                        ) else ButtonDefaults.buttonColors(),
                        modifier = Modifier.focusRequester(primaryFocus)
                            .focusRing(PillShape, MaterialTheme.colorScheme.onSurface)
                            .semantics { if (busy) disabled() },
                    ) {
                        Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                busy -> "Downloading…"
                                state.inLibrary.isNotEmpty() -> "Download again"
                                else -> "Download & install"
                            }
                        )
                    }
                    if (state.discs.size > 1) {
                        OutlinedButton(
                            onClick = { if (!busy) viewModel.downloadAllDiscs() },
                            colors = if (busy) ButtonDefaults.outlinedButtonColors(contentColor = dimmed) else ButtonDefaults.outlinedButtonColors(),
                            modifier = Modifier.focusRing(PillShape).semantics { if (busy) disabled() },
                        ) {
                            Text("All ${state.discs.size} discs")
                        }
                    }
                    if (state.install != null) {
                        OutlinedButton(onClick = { confirmRemove = true }, modifier = Modifier.focusRing(PillShape)) {
                            Text("Remove from library")
                        }
                    }
                    TextButton(
                        onClick = { navController.navigate(NavRoutes.Downloads.route) },
                        modifier = Modifier.focusRing(PillShape),
                    ) { Text("Downloads") }
                }

                if (state.versions.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text("Other versions (${state.versions.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    state.versions.forEach { v ->
                        VersionRow(v) {
                            navController.navigate(NavRoutes.Details.of(v.id)) {
                                popUpTo(NavRoutes.Details.route) { inclusive = true }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** Material buttons are pills: the focus outline follows their shape. */
private val PillShape = RoundedCornerShape(50)

@Composable
private fun Fact(text: String) {
    Surface(shape = RoundedCornerShape(8.dp), tonalElevation = 4.dp, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

@Composable
private fun VersionRow(file: DownloadableFileEntity, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        border = if (focused) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        tonalElevation = if (focused) 6.dp else 1.dp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).onFocusChanged { focused = it.isFocused },
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(file.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle(file) + flagLabels(file).joinToString("") { " · $it" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
