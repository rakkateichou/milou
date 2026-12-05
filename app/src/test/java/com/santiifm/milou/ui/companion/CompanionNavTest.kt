package com.santiifm.milou.ui.companion

import androidx.navigation.NavDestination
import androidx.navigation.NavDestinationBuilder
import androidx.navigation.NavType
import androidx.navigation.Navigator
import androidx.navigation.createGraph
import androidx.navigation.testing.TestNavHostController
import com.santiifm.milou.ui.navigation.NavRoutes
import com.santiifm.milou.ui.navigation.goToTab
import com.santiifm.milou.ui.screens.browse.BrowseFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Taps on the bottom screen open pages on top: on a real NavController with the app's routes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompanionNavTest {
    private val home = NavRoutes.Home.route
    private lateinit var nav: TestNavHostController

    @Before
    fun setUp() {
        BrowseFocus.focusFirst()
        nav = TestNavHostController(RuntimeEnvironment.getApplication())
        val pages = nav.navigatorProvider.getNavigator<Navigator<NavDestination>>("test")
        nav.graph = nav.createGraph(startDestination = home) {
            destination(NavDestinationBuilder(pages, home))
            destination(NavDestinationBuilder(pages, NavRoutes.Details.route).apply {
                argument("id") { type = NavType.LongType }
            })
            listOf(NavRoutes.Downloads.route, NavRoutes.Sources.route, NavRoutes.Settings.route)
                .forEach { destination(NavDestinationBuilder(pages, it)) }
        }
    }

    private fun stack() = nav.currentBackStack.value.mapNotNull { e ->
        e.destination.route?.let { if (it == NavRoutes.Details.route) NavRoutes.Details.of(e.arguments!!.getLong("id")) else it }
    }

    @Test
    fun `a game from Browse opens its page, and B comes back to its card`() {
        nav.openFromCompanion(CompanionRequest.OpenDetails(5))
        assertEquals(listOf(home, "details/5"), stack())
        assertTrue(BrowseFocus.claim(5, isFirst = false))
    }

    @Test
    fun `another version replaces the game's page, the same one changes nothing`() {
        nav.navigate(NavRoutes.Details.of(5))
        nav.openFromCompanion(CompanionRequest.OpenDetails(9))
        assertEquals(listOf(home, "details/9"), stack())
        val top = nav.currentBackStackEntry
        nav.openFromCompanion(CompanionRequest.OpenDetails(9))
        assertEquals(listOf(home, "details/9"), stack())
        assertTrue("the same entry", top === nav.currentBackStackEntry)
    }

    @Test
    fun `a game from another page goes on top of it`() {
        nav.goToTab(NavRoutes.Downloads.route)
        nav.openFromCompanion(CompanionRequest.OpenDetails(3))
        assertEquals(listOf(home, NavRoutes.Downloads.route, "details/3"), stack())
    }

    @Test
    fun `the downloads pill opens the Downloads tab`() {
        nav.navigate(NavRoutes.Details.of(5))
        nav.openFromCompanion(CompanionRequest.OpenDownloads)
        assertEquals(listOf(home, NavRoutes.Downloads.route), stack())
        nav.goToTab(home)
        assertEquals(listOf(home), stack())
    }
}
