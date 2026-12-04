package com.santiifm.milou.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.core.platform.PlatformCatalog
import com.santiifm.milou.data.library.FrontendNotifier
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.DEFAULT_LIBRARY_ROOT
import com.santiifm.milou.data.local.dao.ConsoleDao
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** A milou console and the library folder its games go to (null: none, they go to Download/Milou). */
data class ConsoleFolder(val consoleId: String, val consoleName: String, val folder: String?, val overridden: Boolean)

data class LibrarySettingsState(
    val libraryMode: Boolean = true,
    val root: String = DEFAULT_LIBRARY_ROOT,
    val keepZip: Boolean = true,
    val discLayout: String = "SUBFOLDER",
    val romsTreeUri: String = "",
    val allFilesAccess: Boolean = false,
    val consoles: List<ConsoleFolder> = emptyList(),
    val entries: Int = 0,
    val scanning: Boolean = false,
)

/** Milou r: settings of the ES-DE style ROM library. */
@HiltViewModel
class LibrarySettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val locator: LibraryLocator,
    private val scanner: LibraryScanner,
    private val libraryDao: LibraryDao,
    consoleDao: ConsoleDao,
) : ViewModel() {
    private val access = MutableStateFlow(locator.hasAllFilesAccess())
    private val entries = MutableStateFlow(0)

    private val basics = combine(
        settings.libraryMode, settings.libraryRoot, settings.keepZip, settings.discLayout, settings.romsTreeUri,
    ) { mode, root, zip, layout, uri -> LibrarySettingsState(mode, root, zip, layout, uri) }

    private val folders = combine(consoleDao.getAllConsoles(), settings.platformOverrides) { consoles, overrides ->
        consoles.sortedBy { it.name.lowercase() }.map { c ->
            val o = overrides[c.id]
            ConsoleFolder(c.id, c.name, PlatformCatalog.forConsole(c.id, c.name, o)?.id, o != null)
        }
    }

    val state: StateFlow<LibrarySettingsState> =
        combine(basics, folders, access, entries, scanner.scanning) { b, f, a, e, s ->
            b.copy(consoles = f, allFilesAccess = a, entries = e, scanning = s)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibrarySettingsState())

    init {
        viewModelScope.launch { scanner.changes.collect { entries.value = libraryDao.entryCount() } }
    }

    fun refreshAccess() {
        val now = locator.hasAllFilesAccess()
        if (now != access.value) {
            access.value = now
            if (now) rescan()
        }
    }

    fun setLibraryMode(on: Boolean) = viewModelScope.launch { settings.setLibraryMode(on) }
    fun setKeepZip(on: Boolean) = viewModelScope.launch { settings.setKeepZip(on) }
    fun setDiscLayout(layout: String) = viewModelScope.launch { settings.setDiscLayout(layout) }
    fun setRomsTreeUri(uri: String) = viewModelScope.launch { settings.setRomsTreeUri(uri) }

    /** Returns an error to show, or null when the folder was taken. */
    fun setRoot(path: String): String? {
        val p = path.trim().trimEnd('/')
        if (!p.startsWith("/")) return "Use a full path, like $DEFAULT_LIBRARY_ROOT"
        viewModelScope.launch {
            settings.setLibraryRoot(p)
            scanner.scanAll()
        }
        return null
    }

    /** Maps a console to another library folder; blank goes back to the built-in one. */
    fun setFolder(consoleId: String, folder: String) {
        val clean = sanitizeFolder(folder)
        viewModelScope.launch {
            settings.setPlatformOverride(consoleId, clean)
            locator.forget()
            scanner.scanConsole(consoleId)
        }
    }

    fun rescan() = viewModelScope.launch { scanner.scanAll() }

    companion object {
        /** A single folder name: no separators, no "." or ".." (overrides are names under the library root). */
        fun sanitizeFolder(folder: String): String {
            val f = folder.trim().filter { it.isLetterOrDigit() || it in "-_ ." }.trim()
            return if (f.isEmpty() || f.all { it == '.' }) "" else f
        }

        /** The storage document id of a path in primary shared storage ("primary:ROMs"), or null. */
        fun primaryDocId(path: String): String? {
            val storage = "/storage/emulated/0"
            val p = path.trimEnd('/')
            return when {
                p.startsWith("$storage/") -> "primary:" + p.removePrefix("$storage/")
                p.startsWith("/sdcard/") -> "primary:" + p.removePrefix("/sdcard/")
                else -> null
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibrarySettingsSection(viewModel: LibrarySettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshAccess() }

    val rootDocId = LibrarySettingsViewModel.primaryDocId(state.root)
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: SecurityException) {}
            viewModel.setRomsTreeUri(uri.toString())
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Text("ROM library", style = MaterialTheme.typography.titleLarge)
        Text(
            "Games install straight into an ES-DE style library: ROMs/<platform>/, the folders Cocoon, ES-DE and " +
                "Daijishō read. Archives are unpacked for disc systems, kept as .zip for cartridge systems, " +
                "multi-disc games get an .m3u, BIOS files go to ROMs/bios.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SwitchRow("Install into the ROM library", state.libraryMode, viewModel::setLibraryMode)

        // All files access: needed to write to ROMs/ with plain file access.
        if (state.allFilesAccess) {
            Text("✓ All files access granted", color = MaterialTheme.colorScheme.primary)
        } else {
            Text(
                "Milou r needs \"All files access\" to write into $DEFAULT_LIBRARY_ROOT. Until then downloads go to the " +
                    "download folder below.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                }
                try { context.startActivity(intent) } catch (_: Exception) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }
            }) { Text("Grant all files access") }
        }

        // Library root
        var rootText by remember(state.root) { mutableStateOf(state.root) }
        var rootError by remember { mutableStateOf<String?>(null) }
        OutlinedTextField(
            value = rootText,
            onValueChange = { rootText = it; rootError = null },
            label = { Text("Library folder") },
            singleLine = true,
            isError = rootError != null,
            supportingText = { Text(rootError ?: "${state.entries} games found${if (state.scanning) " · scanning…" else ""}") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (rootText.trim().trimEnd('/') != state.root) {
                Button(onClick = { rootError = viewModel.setRoot(rootText) }) { Text("Use this folder") }
                TextButton(onClick = { rootText = state.root; rootError = null }) { Text("Undo") }
            }
            OutlinedButton(onClick = { viewModel.rescan() }, enabled = !state.scanning) { Text("Rescan library") }
            if (state.scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }

        // Frontend refresh grant
        Text("Frontend refresh", style = MaterialTheme.typography.titleMedium)
        val treeDocId = state.romsTreeUri.takeIf { it.isNotEmpty() }?.let {
            try { DocumentsContract.getTreeDocumentId(Uri.parse(it)) } catch (_: Exception) { null }
        }
        Text(
            when {
                treeDocId == null -> "Pick the library folder once so Milou r can tell Cocoon and other frontends " +
                    "right away when a game arrives (they also notice on their next scan)."
                rootDocId != null && treeDocId != rootDocId -> "The folder picked ($treeDocId) isn't the library folder ($rootDocId). Pick it again."
                else -> "✓ Frontends are told about new games ($treeDocId)"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (treeDocId != null && rootDocId != null && treeDocId != rootDocId) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = {
            val initial = rootDocId?.let { DocumentsContract.buildDocumentUri(FrontendNotifier.AUTHORITY, it) }
            try { treePicker.launch(initial) } catch (_: Exception) {}
        }) { Text(if (treeDocId == null) "Pick library folder" else "Pick again") }

        // Archives and discs
        SwitchRow(
            "Keep .zip for cartridge systems",
            state.keepZip,
            viewModel::setKeepZip,
            "RetroArch and most emulators of cartridge systems read zips. Off: always unpack.",
        )
        Text("Multi-disc games", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.discLayout == "SUBFOLDER",
                onClick = { viewModel.setDiscLayout("SUBFOLDER") },
                label = { Text("Game folder + .m3u") },
            )
            FilterChip(
                selected = state.discLayout == "FLAT",
                onClick = { viewModel.setDiscLayout("FLAT") },
                label = { Text("Discs side by side + .m3u") },
            )
        }

        // Console → folder
        Text("Console folders", style = MaterialTheme.typography.titleMedium)
        var editing by remember { mutableStateOf<ConsoleFolder?>(null) }
        state.consoles.forEach { c -> ConsoleFolderRow(c, state.root) { editing = c } }
        editing?.let { c ->
            FolderDialog(c, onDismiss = { editing = null }) { folder ->
                viewModel.setFolder(c.consoleId, folder)
                editing = null
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Text("Download folder (used when the library is off)", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, hint: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ConsoleFolderRow(c: ConsoleFolder, root: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        border = if (focused) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        tonalElevation = if (focused) 6.dp else 1.dp,
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(c.consoleName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                c.folder?.let { File(root).name + "/" + it + if (c.overridden) " (custom)" else "" } ?: "Download/Milou (no folder)",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (c.overridden) FontWeight.Bold else FontWeight.Normal,
                color = if (c.folder == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderDialog(c: ConsoleFolder, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(if (c.overridden) c.folder.orEmpty() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(c.consoleName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Folder under the library for this console. Leave empty for the built-in one" +
                        (PlatformCatalog.forConsole(c.consoleId, c.consoleName)?.let { " (${it.id})" } ?: "") + ".",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Folder") },
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlatformCatalog.ALL.forEach { p ->
                        FilterChip(selected = text == p.id, onClick = { text = p.id }, label = { Text(p.id) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave("") }) { Text("Built-in") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
