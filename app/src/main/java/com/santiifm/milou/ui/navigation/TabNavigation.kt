package com.santiifm.milou.ui.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination

/**
 * What a rail or bottom-bar item does.
 *
 * Browse is the home page: its item always shows the browse grid. It pops whatever sits above it (a game's page,
 * Downloads opened from one, Sources opened from an empty catalog) without saving it. Saving it was the bug: the pop
 * stored those pages as Browse's own saved stack, and navigating to Browse with restoreState put them straight back,
 * so after a game's page > Downloads the Browse item did nothing.
 *
 * The other items switch pages the usual way, saving and restoring each page's state.
 */
fun NavController.goToTab(route: String) {
    val home = graph.findStartDestination()
    if (route == home.route) {
        popBackStack(home.id, inclusive = false, saveState = false)
        return
    }
    navigate(route) {
        popUpTo(home.id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
