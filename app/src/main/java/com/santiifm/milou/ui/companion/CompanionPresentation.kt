package com.santiifm.milou.ui.companion

import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.santiifm.milou.R
import com.santiifm.milou.ui.theme.MilouTheme

/**
 * Milou r: the companion's window on the second screen. A Presentation (TYPE_PRESENTATION), not an activity: it
 * never takes the focus, so the controller and the keyboard stay on the top screen, and Cocoon's activity under it
 * keeps its place.
 *
 * Its context is a window context for that display, not [activity]. The content must not look for an activity in it:
 * no hiltViewModel or viewModel calls, no casts to an activity, no new windows (dialogs, popups, menus) and no
 * activity starts. See CompanionScreen.kt.
 *
 * The window is not tied to the activity's token: it stays until dismissed, which [CompanionHost] does.
 */
internal class CompanionPresentation(
    private val activity: ComponentActivity,
    display: Display,
    private val content: @Composable () -> Unit,
) : Presentation(activity, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val w = window ?: return
        // Compose needs a lifecycle and a saved-state registry: the activity's (the window follows it anyway).
        w.decorView.setViewTreeLifecycleOwner(activity)
        w.decorView.setViewTreeViewModelStoreOwner(activity)
        w.decorView.setViewTreeSavedStateRegistryOwner(activity)
        setContentView(ComposeView(context).apply {
            // Its own id: with the default one it would take the activity's saved Compose state (the navigation
            // back stack after a rotation), as both would save under the same key.
            id = R.id.milou_companion_root
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { MilouTheme { content() } }
        })
        // Set after the decor exists, so the theme can't undo them. show() adds the window with these.
        w.setWindowAnimations(0) // comes and goes with Milou r, no fade over Cocoon
        w.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.attributes = w.attributes.apply {
                // The whole display, the system's strip at the bottom included: a tap there would otherwise reach
                // Cocoon's activity under it and move the focus (and the controller) to the bottom screen. The
                // presentation theme already gives 0; this keeps it so if the theme changes.
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        WindowCompat.setDecorFitsSystemWindows(w, false)
        w.setBackgroundDrawable(ColorDrawable(surfaceArgb(context))) // no white flash (the XML theme is light)
        setCancelable(false)
    }

    /**
     * After a show() that threw: show() runs onStart(), which registers the presentation's display listener, before
     * it adds the window, and dismiss() does nothing for a window that was never added. Without this the display
     * manager would keep the listener, and through it this presentation and the activity, for good.
     */
    fun abandon() = onStop()
}

/** The surface colour MilouTheme uses (it only changes primary, secondary and tertiary) for the system's mode. */
private fun surfaceArgb(context: Context): Int {
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return (if (night) darkColorScheme() else lightColorScheme()).surface.toArgb()
}
