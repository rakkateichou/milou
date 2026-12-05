package com.santiifm.milou.ui.companion

import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.Display
import androidx.activity.ComponentActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.Shadows.shadowOf

/** The companion window against a real activity lifecycle and Robolectric's displays, with a fake window. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompanionHostTest {
    /** As CompanionViewModel puts it together. */
    private class FakeSource : CompanionSource {
        val scope = MainScope()
        val hide = CompanionHide()
        override val enabled = MutableStateFlow(true)
        override val hidden: StateFlow<Boolean> get() = hide.hidden
        override fun onForeground() = hide.onForeground()
        override fun onBackground(recreating: Boolean) = hide.onBackground(recreating)

        init {
            hide.followSwitch(enabled, scope)
        }
    }

    private class FakeWindow(override val displayId: Int, private val onSelf: (CompanionWindow) -> Unit) : CompanionWindow {
        var dismissed = false
        var goneBySystem = false
        override fun dismiss() {
            dismissed = true
        }

        /** The system took the window away (display removed or changed under it). */
        fun systemDismiss() {
            goneBySystem = true
            onSelf(this)
        }
    }

    private val source = FakeSource()
    private val opened = mutableListOf<FakeWindow>()
    private val factory: (Display, (CompanionWindow) -> Unit) -> CompanionWindow? = { display, onSelf ->
        FakeWindow(display.displayId, onSelf).also { opened += it }
    }
    private lateinit var controller: ActivityController<ComponentActivity>
    private var bottom = 0

    private val displays get() = RuntimeEnvironment.getApplication().getSystemService(DisplayManager::class.java)

    private fun live() = opened.filter { !it.dismissed && !it.goneBySystem }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** A trusted presentation display, like the Thor's bottom screen. */
    private fun addBottomScreen(): Int {
        val id = ShadowDisplayManager.addDisplay("w538dp-h468dp")
        shadowOf(displays.getDisplay(id)).setFlags(Display.FLAG_PRESENTATION or FLAG_TRUSTED)
        idle()
        return id
    }

    private fun begin() {
        controller.create()
        CompanionHost.install(controller.get(), source, factory)
        controller.start()
        idle()
    }

    /** The display listeners registered with the framework right now. */
    private fun displayListeners(): Int {
        val global = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null)
        val field = global.javaClass.getDeclaredField("mDisplayListeners").apply { isAccessible = true }
        return (field.get(global) as Collection<*>).size
    }

    @Before
    fun setUp() {
        bottom = addBottomScreen()
        controller = Robolectric.buildActivity(ComponentActivity::class.java)
    }

    @After
    fun tearDown() {
        source.scope.cancel()
    }

    @Test
    fun `start shows one window on the bottom screen, stop takes it away`() {
        val listenersBefore = displayListeners()
        begin()
        assertEquals(listOf(bottom), live().map { it.displayId })
        assertEquals(listenersBefore + 1, displayListeners())

        controller.stop()
        idle()
        assertTrue(live().isEmpty())
        assertEquals("the display listener goes with it", listenersBefore, displayListeners())

        controller.restart()
        idle()
        assertEquals("a fresh window", 2, opened.size)
        assertEquals(1, live().size)
    }

    @Test
    fun `the bottom screen going and coming back`() {
        begin()
        ShadowDisplayManager.removeDisplay(bottom)
        idle()
        assertTrue(live().isEmpty())

        val again = addBottomScreen()
        assertEquals(listOf(again), live().map { it.displayId })

        shadowOf(displays.getDisplay(again)).setState(Display.STATE_OFF)
        idle()
        assertTrue("turned off", live().isEmpty())
        shadowOf(displays.getDisplay(again)).setState(Display.STATE_ON)
        idle()
        assertEquals(listOf(again), live().map { it.displayId })
    }

    @Test
    fun `switched off it never shows, not even for a moment`() {
        source.enabled.value = false
        begin()
        assertTrue(opened.isEmpty())

        source.enabled.value = true
        idle()
        assertEquals(1, live().size)
        source.enabled.value = false
        idle()
        assertTrue(live().isEmpty())
    }

    @Test
    fun `Hide lasts until the next start`() {
        begin()
        controller.resume()
        source.hide.hide()
        idle()
        assertTrue(live().isEmpty())

        controller.pause().stop()
        controller.restart().resume()
        idle()
        assertFalse(source.hidden.value)
        assertEquals(1, live().size)
    }

    @Test
    fun `Hide takes the window away after the tap on it is handled, not during it`() {
        begin()
        controller.resume()
        source.hide.hide() // in the companion's own click handler
        assertEquals("still there while the tap is being handled", 1, live().size)
        idle()
        assertTrue(live().isEmpty())
    }

    @Test
    fun `after Hide, turning the Settings switch off and on shows it again at once`() {
        begin()
        controller.resume()
        source.hide.hide()
        idle()
        assertTrue(live().isEmpty())

        source.enabled.value = false
        idle()
        assertTrue(live().isEmpty())
        source.enabled.value = true
        idle()
        assertFalse(source.hidden.value)
        assertEquals(1, live().size)
    }

    @Test
    fun `Hide survives a rotation`() {
        begin()
        controller.resume()
        source.hide.hide()
        idle()

        val config = Configuration(controller.get().resources.configuration)
        config.orientation =
            if (config.orientation == Configuration.ORIENTATION_PORTRAIT) Configuration.ORIENTATION_LANDSCAPE
            else Configuration.ORIENTATION_PORTRAIT
        controller.configurationChange(config) // a new activity, as MainActivity would be
        CompanionHost.install(controller.get(), source, factory)
        idle()
        assertTrue(source.hidden.value)
        assertTrue(live().isEmpty())
        assertEquals(1, opened.size)
    }

    @Test
    fun `a window the system took away comes back while started`() {
        begin()
        val first = live().single()
        first.systemDismiss()
        idle()
        assertEquals(2, opened.size)
        assertEquals(1, live().size)
    }

    @Test
    fun `a system dismissal that arrives after stop doesn't show it again`() {
        begin()
        live().single().systemDismiss() // posted to the main thread...
        controller.stop() // ...which stops first
        idle()
        assertTrue(live().isEmpty())
        assertEquals(1, opened.size)
    }

    @Test
    fun `backing out of the app takes the window away at pause`() {
        begin()
        controller.resume()
        controller.get().finish()
        controller.pause()
        assertTrue(live().isEmpty())
    }

    @Test
    fun `nothing without a second screen`() {
        ShadowDisplayManager.removeDisplay(bottom)
        idle()
        begin()
        controller.resume()
        assertTrue(opened.isEmpty())
    }
}
