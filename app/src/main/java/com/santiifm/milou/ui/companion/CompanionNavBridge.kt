package com.santiifm.milou.ui.companion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.santiifm.milou.ui.navigation.NavRoutes
import com.santiifm.milou.ui.navigation.goToTab
import com.santiifm.milou.ui.screens.browse.BrowseFocus

/**
 * Milou r: connects the top screen's navigation and the companion, both ways. The companion learns which page is
 * on top; its taps open pages there. Call once, in the activity's composition (the top screen's).
 */
@Composable
fun CompanionNavBridge(navController: NavHostController, vm: CompanionViewModel) {
    val entry by navController.currentBackStackEntryAsState()
    LaunchedEffect(entry?.id) {
        vm.onPage(entry?.destination?.route, entry?.arguments?.getLong("id"))
    }
    val keyboard by rememberUpdatedState(LocalSoftwareKeyboardController.current)
    LaunchedEffect(navController) {
        vm.navRequests.collect {
            keyboard?.hide() // the on-screen keyboard, if the search field on top had it open
            navController.openFromCompanion(it)
        }
    }
}

/** Shows what the companion asked for on top. */
fun NavController.openFromCompanion(request: CompanionRequest) {
    when (request) {
        is CompanionRequest.OpenDetails -> {
            val current = currentBackStackEntry
            when (current?.destination?.route) {
                // Another version: it replaces the game's page, as the Versions list on top does.
                NavRoutes.Details.route -> {
                    if (current.arguments?.getLong("id") == request.id) return
                    navigate(NavRoutes.Details.of(request.id)) {
                        popUpTo(NavRoutes.Details.route) { inclusive = true }
                    }
                }
                NavRoutes.Home.route -> {
                    BrowseFocus.returnTo(request.id) // B comes back to that game's card
                    navigate(NavRoutes.Details.of(request.id)) { launchSingleTop = true }
                }
                else -> navigate(NavRoutes.Details.of(request.id)) { launchSingleTop = true }
            }
        }
        CompanionRequest.OpenDownloads -> goToTab(NavRoutes.Downloads.route)
    }
}
