package com.santiifm.milou.ui.companion

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import com.santiifm.milou.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowWindowManagerImpl
import com.santiifm.milou.data.service.DownloadKey

/**
 * The companion's window: never focusable, the whole display, the activity's owners, its own saved-state key. On
 * Android 13 (the Thor's) as well as 15.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 35])
class CompanionPresentationTest {
    private lateinit var activity: ComponentActivity
    private lateinit var display: Display

    @Before
    fun setUp() {
        val id = ShadowDisplayManager.addDisplay("w538dp-h468dp")
        val displays = RuntimeEnvironment.getApplication().getSystemService(DisplayManager::class.java)
        display = displays.getDisplay(id)
        shadowOf(display).setFlags(Display.FLAG_PRESENTATION or FLAG_TRUSTED)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `the window never takes the focus and covers the whole display`() {
        val presentation = CompanionPresentation(activity, display) {}
        presentation.create()
        val attrs = presentation.window!!.attributes

        assertTrue("never focusable", attrs.flags and LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(attrs.flags and LayoutParams.FLAG_LAYOUT_IN_SCREEN != 0)
        assertTrue(attrs.flags and LayoutParams.FLAG_LAYOUT_NO_LIMITS != 0)
        assertFalse("no dimming", attrs.flags and LayoutParams.FLAG_DIM_BEHIND != 0)
        assertEquals("the system's strip at the bottom too", 0, attrs.fitInsetsTypes)
        assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, attrs.layoutInDisplayCutoutMode)
        assertEquals("TYPE_PRESENTATION (hidden constant)", LayoutParams.FIRST_SYSTEM_WINDOW + 37, attrs.type)
        assertEquals(LayoutParams.MATCH_PARENT, attrs.width)
        assertEquals(LayoutParams.MATCH_PARENT, attrs.height)
        assertEquals("no animations over Cocoon", 0, attrs.windowAnimations)
    }

    @Test
    fun `Compose gets the activity's owners and its own id, in a context that isn't the activity`() {
        val presentation = CompanionPresentation(activity, display) {}
        presentation.create()
        val decor = presentation.window!!.decorView

        assertSame(activity, decor.findViewTreeLifecycleOwner())
        assertSame(activity, decor.findViewTreeSavedStateRegistryOwner())
        assertSame(activity, decor.findViewTreeViewModelStoreOwner())
        assertTrue(decor.findViewById<View>(R.id.milou_companion_root) is ComposeView)
        assertFalse("the content's context is the display's window context", presentation.context is Activity)
        assertEquals(display.displayId, presentation.context.display.displayId)
    }

    @Test
    fun `shown, it saves under its own key, not the activity's`() {
        val presentation = CompanionPresentation(activity, display) { Text("Companion") }
        presentation.show()
        idle()
        assertTrue(presentation.isShowing)
        val registry = activity.savedStateRegistry
        assertNotNull(registry.getSavedStateProvider("SaveableStateRegistry:${R.id.milou_companion_root}"))
        assertNull(
            "the activity's own key (its ComposeView has no id) stays free for the activity",
            registry.getSavedStateProvider("SaveableStateRegistry:${View.NO_ID}"),
        )

        presentation.dismiss()
        idle()
        assertFalse(presentation.isShowing)
        assertNull(registry.getSavedStateProvider("SaveableStateRegistry:${R.id.milou_companion_root}"))
    }

    @Test
    @Config(shadows = [RefusingWindowManager::class])
    fun `a display that refuses the window keeps nothing of it`() {
        val before = displayListeners()
        val window = PresentationWindow.open(activity, display, {}, onSelfDismissed = {})
        assertNull(window)
        assertEquals("the presentation's display listener (and with it the activity) is let go", before, displayListeners())
    }

    /** The display listeners registered with the framework right now. */
    private fun displayListeners(): Int {
        val global = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null)
        val field = global.javaClass.getDeclaredField("mDisplayListeners").apply { isAccessible = true }
        return (field.get(global) as Collection<*>).size
    }

    @Test
    fun `the companion's content composes in the window`() {
        val presentation = CompanionPresentation(activity, display) {
            CompanionContent(CompanionUi.Empty, NoActions)
        }
        presentation.show()
        idle()
        assertTrue(presentation.isShowing)
        presentation.dismiss()
        idle()
    }

    private object NoActions : CompanionActions {
        override fun openDetails(id: Long) = Unit
        override fun openDownloads() = Unit
        override fun hide() = Unit
        override fun act(file: com.santiifm.milou.data.local.entity.DownloadableFileEntity, action: GameAction) = Unit
        override fun stop(key: DownloadKey) = Unit
        override fun retry(key: DownloadKey) = Unit
        override fun retryFailed() = Unit
        override fun showTab(detailsId: Long, tab: DetailsTab) = Unit
        override fun listScrolled(detailsId: Long, tab: DetailsTab, firstVisible: Int) = Unit
    }
}

/**
 * A display that refuses presentation windows, as the window manager does when the display was removed between
 * picking it and adding the window (InvalidDisplayException from addView, after the presentation's onStart).
 */
@Implements(className = "android.view.WindowManagerImpl", isInAndroidSdk = false)
class RefusingWindowManager : ShadowWindowManagerImpl() {
    @Implementation
    override fun addView(view: View, layoutParams: ViewGroup.LayoutParams) {
        if ((layoutParams as? LayoutParams)?.type == LayoutParams.FIRST_SYSTEM_WINDOW + 37) { // TYPE_PRESENTATION
            throw WindowManager.InvalidDisplayException("display removed")
        }
        super.addView(view, layoutParams)
    }
}
