package com.santiifm.milou.ui.companion

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.santiifm.milou.di.CompanionEntryPoint
import dagger.hilt.android.EntryPointAccessors

/**
 * Milou r: the companion's switch, in Settings > ROM library. Only shown while there is a second screen for it
 * (checked again whenever Settings comes back to the front).
 */
@Composable
fun CompanionSettingsRow() {
    val context = LocalContext.current
    val prefs = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, CompanionEntryPoint::class.java).companionPrefs()
    }
    var available by remember { mutableStateOf(hasCompanionDisplay(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { available = hasCompanionDisplay(context) }
    if (!available) return

    val enabled by prefs.enabled.collectAsState()
    Text("Second screen", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Game companion on the second screen", style = MaterialTheme.typography.titleMedium)
            Text(
                "Shows the game under the D-pad, downloads and touch buttons on the bottom screen while Milou r is " +
                    "open. Cocoon's bottom screen comes back when you leave. Hide on the bottom screen turns it off " +
                    "until you next open Milou r, or until you turn this switch off and on again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = enabled, onCheckedChange = prefs::setEnabled)
    }
}
