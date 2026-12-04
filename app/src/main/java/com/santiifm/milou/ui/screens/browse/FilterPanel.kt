package com.santiifm.milou.ui.screens.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.santiifm.milou.core.browse.LibraryState
import com.santiifm.milou.core.browse.SourceKind
import com.santiifm.milou.core.naming.RomFlags
import com.santiifm.milou.ui.input.focusRing

private data class SizeRange(val label: String, val min: Long?, val max: Long?)

private val SIZES = listOf(
    SizeRange("Any size", null, null),
    SizeRange("< 64 MB", null, 64L shl 20),
    SizeRange("64 MB – 1 GB", 64L shl 20, 1L shl 30),
    SizeRange("> 1 GB", 1L shl 30, null),
)

/** What "Hide" offers, as [RomFlags] groups. */
private val HIDE = listOf(
    "Betas, protos & demos" to RomFlags.PRERELEASE,
    "Hacks & translations" to RomFlags.HACK,
    "Unlicensed" to RomFlags.UNLICENSED,
    "Pirate" to RomFlags.PIRATE,
    "Re-releases" to RomFlags.RERELEASE,
    "Alternate dumps" to RomFlags.ALT,
    "RA subsets" to RomFlags.SUBSET,
    "BIOS" to RomFlags.BIOS,
    "Bad dumps" to RomFlags.BAD_DUMP,
    "Tools & non-games" to RomFlags.NOT_A_GAME,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterPanel(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = state.spec
    var allRegions by remember { mutableStateOf(false) }
    var allLanguages by remember { mutableStateOf(false) }
    // Opened with the X button: put the D-pad focus in the panel.
    val firstFocus = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(Unit) {
        if (inputMode == InputMode.Keyboard) try { firstFocus.requestFocus() } catch (_: Exception) {}
    }

    Surface(tonalElevation = 3.dp, modifier = modifier) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filters", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = viewModel::resetFilters, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text("Reset") }
                TextButton(onClick = onClose, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text("Close") }
            }

            Section("Library")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(LibraryState.ANY to "Any", LibraryState.NOT_IN_LIBRARY to "Not in library", LibraryState.IN_LIBRARY to "In library")
                    .forEachIndexed { i, (value, label) ->
                        FilterChip(
                            selected = spec.library == value,
                            onClick = { viewModel.setLibrary(value) },
                            label = { Text(label) },
                            modifier = (if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).focusRing(),
                        )
                    }
            }

            Section("Source")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(SourceKind.GAME to "Games", SourceKind.RETROACHIEVEMENTS to "RetroAchievements", SourceKind.MISCELLANEOUS to "Packs & misc")
                    .forEach { (kind, label) ->
                        FilterChip(selected = kind in spec.sources, onClick = { viewModel.toggleSource(kind) }, label = { Text(label) }, modifier = Modifier.focusRing())
                    }
            }

            Section("Region")
            val regions = if (allRegions) state.regions else state.regions.take(10).let { top -> top + spec.regions.filter { it !in top } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                regions.forEach { r ->
                    FilterChip(selected = r in spec.regions, onClick = { viewModel.toggleRegion(r) }, label = { Text(r) }, modifier = Modifier.focusRing())
                }
                if (state.regions.size > 10) {
                    TextButton(onClick = { allRegions = !allRegions }, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text(if (allRegions) "Fewer" else "More…") }
                }
            }

            Section("Language")
            val languages = if (allLanguages) state.languages else state.languages.take(8).let { top -> top + spec.languages.filter { it !in top } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                languages.forEach { l ->
                    FilterChip(selected = l in spec.languages, onClick = { viewModel.toggleLanguage(l) }, label = { Text(l) }, modifier = Modifier.focusRing())
                }
                if (state.languages.size > 8) {
                    TextButton(onClick = { allLanguages = !allLanguages }, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text(if (allLanguages) "Fewer" else "More…") }
                }
            }

            Section("Hide")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HIDE.forEach { (label, flag) ->
                    FilterChip(
                        selected = spec.hiddenFlags and flag == flag,
                        onClick = {
                            // Groups (betas, protos, demos) toggle together.
                            if (spec.hiddenFlags and flag == flag) viewModel.toggleHidden(spec.hiddenFlags and flag)
                            else viewModel.toggleHidden(flag and spec.hiddenFlags.inv())
                        },
                        label = { Text(label) },
                        modifier = Modifier.focusRing(),
                    )
                }
            }

            Section("Size")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SIZES.forEach { s ->
                    FilterChip(
                        selected = spec.minSize == s.min && spec.maxSize == s.max,
                        onClick = { viewModel.setSize(s.min, s.max) },
                        label = { Text(s.label) },
                        modifier = Modifier.focusRing(),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(10.dp))
    HorizontalDivider()
    Text(
        title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
    )
}
