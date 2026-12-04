package com.santiifm.milou.ui.navigation

import androidx.navigation.NavDestination
import androidx.navigation.NavDestinationBuilder
import androidx.navigation.Navigator
import androidx.navigation.createGraph
import androidx.navigation.testing.TestNavHostController
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The rail and bottom bar, on a real NavController: the same routes as the app's NavHost. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TabNavigationTest {
    private val home = NavRoutes.Home.route
    private val downloads = NavRoutes.Downloads.route
    private val sources = NavRoutes.Sources.route
    private lateinit var nav: TestNavHostController

    @Before
    fun setUp() {
        nav = TestNavHostController(RuntimeEnvironment.getApplication())
        val pages = nav.navigatorProvider.getNavigator<Navigator<NavDestination>>("test")
        nav.graph = nav.createGraph(startDestination = home) {
            listOf(home, NavRoutes.Details.route, downloads, sources, NavRoutes.Settings.route)
                .forEach { destination(NavDestinationBuilder(pages, it)) }
        }
    }

    private fun stack() = nav.currentBackStack.value.mapNotNull { it.destination.route }

    @Test
    fun browseAfterDownloadsOpenedFromAGamesPageShowsBrowse() {
        nav.navigate(NavRoutes.Details.of(7))
        nav.navigate(downloads) // the Downloads button on a game's page
        nav.goToTab(home)
        assertEquals(listOf(home), stack())
    }

    @Test
    fun browseOnAGamesPageGoesBackToTheGrid() {
        nav.navigate(NavRoutes.Details.of(7))
        nav.goToTab(home)
        assertEquals(listOf(home), stack())
    }

    @Test
    fun browseAfterSourcesOpenedFromBrowseShowsBrowse() {
        nav.navigate(sources) // the Sources button on an empty catalog
        nav.goToTab(home)
        assertEquals(listOf(home), stack())
    }

    @Test
    fun browseStillWorksAfterTheSameTripTwice() {
        repeat(2) {
            nav.navigate(NavRoutes.Details.of(7))
            nav.navigate(downloads)
            nav.goToTab(home)
            assertEquals(listOf(home), stack())
        }
    }

    @Test
    fun otherItemsSwitchPagesOverBrowse() {
        nav.goToTab(downloads)
        assertEquals(listOf(home, downloads), stack())
        nav.goToTab(sources)
        assertEquals(listOf(home, sources), stack())
        nav.goToTab(home)
        assertEquals(listOf(home), stack())
        nav.goToTab(downloads)
        assertEquals(listOf(home, downloads), stack())
    }

    @Test
    fun leavingAGamesPageForAnotherItemThenBackGivesTheGrid() {
        nav.navigate(NavRoutes.Details.of(7))
        nav.goToTab(downloads)
        assertEquals(listOf(home, downloads), stack())
        nav.goToTab(home)
        assertEquals(listOf(home), stack())
    }
}
