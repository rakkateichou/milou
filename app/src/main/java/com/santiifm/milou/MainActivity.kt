package com.santiifm.milou

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.santiifm.milou.ui.companion.CompanionHost
import com.santiifm.milou.ui.companion.CompanionNavBridge
import com.santiifm.milou.ui.companion.CompanionViewModel
import com.santiifm.milou.ui.companion.LocalCompanion
import com.santiifm.milou.ui.components.MilouTopBar
import com.santiifm.milou.ui.input.GamepadShortcuts
import com.santiifm.milou.ui.input.LocalGamepadShortcuts
import com.santiifm.milou.ui.input.focusRing
import com.santiifm.milou.ui.navigation.NavRoutes
import com.santiifm.milou.ui.navigation.goToTab
import com.santiifm.milou.ui.screens.AppViewModel
import com.santiifm.milou.ui.screens.browse.BrowseScreen
import com.santiifm.milou.ui.screens.contact.ContactScreen
import com.santiifm.milou.ui.screens.details.DetailsScreen
import com.santiifm.milou.ui.screens.download.DownloadScreen
import com.santiifm.milou.ui.screens.settings.SettingsScreen
import com.santiifm.milou.ui.screens.sources.SourcesScreen
import com.santiifm.milou.ui.screens.sources.SourcesViewModel
import com.santiifm.milou.ui.theme.MilouTheme
import dagger.hilt.android.AndroidEntryPoint

/** Milou r: the destinations of the navigation rail (landscape) / bar (portrait). */
private data class Destination(val route: String, val label: String, val icon: Int)

private val DESTINATIONS = listOf(
    Destination(NavRoutes.Home.route, "Browse", R.drawable.ic_search),
    Destination(NavRoutes.Downloads.route, "Downloads", R.drawable.ic_download),
    Destination(NavRoutes.Sources.route, "Sources", R.drawable.ic_folder),
    Destination(NavRoutes.Settings.route, "Settings", R.drawable.ic_settings),
    Destination(NavRoutes.Contact.route, "About", R.drawable.ic_gamepad),
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val shortcuts = GamepadShortcuts()
    private val companion: CompanionViewModel by viewModels() // Milou r: second-screen companion

    /** Gamepad shortcut buttons go to the screen on show before focus handling sees them. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        shortcuts.dispatch(event) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Milou r: transparent system bars with the app drawn behind them, icons light or dark with the system
        // theme (as MilouTheme). Before, Android 13 drew the status bar in the XML theme's light-theme grey.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        CompanionHost.attach(this, companion) // Milou r
        setContent {
            CompositionLocalProvider(LocalGamepadShortcuts provides shortcuts, LocalCompanion provides companion) {
            MilouTheme {
                val context = LocalContext.current
                val sourcesViewModel: SourcesViewModel = hiltViewModel()
                val appViewModel: AppViewModel = hiltViewModel()
                val rescanErrorMessage by sourcesViewModel.rescanErrorMessage.collectAsState()
                val activeDownloads by appViewModel.activeDownloads.collectAsState()

                LaunchedEffect(Unit) {
                    sourcesViewModel.loadDefaultSources(context)
                    appViewModel.onStart()
                }
                // Coming back from the "All files access" screen: look at the library again.
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appViewModel.rescan() }

                if (rescanErrorMessage != null) {
                    AlertDialog(
                        onDismissRequest = { sourcesViewModel.clearRescanError() },
                        title = { Text("Scraping Error") },
                        text = { Text(rescanErrorMessage ?: "") },
                        confirmButton = {
                            TextButton(onClick = { sourcesViewModel.clearRescanError() }) {
                                Text("OK")
                            }
                        }
                    )
                }

                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                CompanionNavBridge(navController, companion) // Milou r
                val currentRoute = navBackStackEntry?.destination?.route ?: NavRoutes.Home.route

                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 600.dp
                    Scaffold(
                        topBar = { MilouTopBar() },
                        bottomBar = {
                            if (!wide) {
                                NavigationBar {
                                    DESTINATIONS.forEach { d ->
                                        NavigationBarItem(
                                            selected = isSelected(currentRoute, d.route),
                                            onClick = { navController.goToTab(d.route) },
                                            icon = { NavIcon(d, activeDownloads) },
                                            label = { Text(d.label) },
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(Modifier.padding(innerPadding).fillMaxSize()) {
                            if (wide) {
                                // Focus coming into the rail lands on the page you're on. That includes focus Android
                                // hands out after the focused button vanished (a row deleted, Details > Downloads),
                                // which otherwise went to the first item, Browse, whatever page was open.
                                val railFocus = remember { DESTINATIONS.associate { it.route to FocusRequester() } }
                                val selectedRoute = DESTINATIONS.firstOrNull { isSelected(currentRoute, it.route) }?.route
                                NavigationRail(
                                    modifier = Modifier.fillMaxHeight()
                                        .focusProperties {
                                            onEnter = {
                                                selectedRoute?.let { route ->
                                                    try { railFocus.getValue(route).requestFocus() } catch (_: Exception) {}
                                                }
                                            }
                                        }
                                        .focusGroup(),
                                ) {
                                    DESTINATIONS.forEach { d ->
                                        NavigationRailItem(
                                            selected = isSelected(currentRoute, d.route),
                                            onClick = { navController.goToTab(d.route) },
                                            icon = { NavIcon(d, activeDownloads) },
                                            label = { Text(d.label) },
                                            modifier = Modifier.focusRequester(railFocus.getValue(d.route))
                                                .focusRing(RoundedCornerShape(16.dp)),
                                        )
                                    }
                                }
                            }
                            NavHost(
                                navController = navController,
                                startDestination = NavRoutes.Home.route,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                composable(NavRoutes.Home.route) { BrowseScreen(navController) }
                                composable(
                                    NavRoutes.Details.route,
                                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                                ) { DetailsScreen(navController) }
                                composable(NavRoutes.Downloads.route) { DownloadScreen(navController) }
                                composable(NavRoutes.Sources.route) { SourcesScreen() }
                                composable(NavRoutes.Settings.route) { SettingsScreen(navController) }
                                composable(NavRoutes.Contact.route) { ContactScreen(navController) }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

private fun isSelected(current: String, route: String) =
    current == route || (route == NavRoutes.Home.route && current == NavRoutes.Details.route)

@Composable
private fun NavIcon(d: Destination, activeDownloads: Int) {
    if (d.route == NavRoutes.Downloads.route && activeDownloads > 0) {
        BadgedBox(badge = { Badge { Text("$activeDownloads") } }) {
            Icon(painterResource(d.icon), contentDescription = d.label, modifier = Modifier.size(24.dp))
        }
    } else {
        Icon(painterResource(d.icon), contentDescription = d.label, modifier = Modifier.size(24.dp))
    }
}
