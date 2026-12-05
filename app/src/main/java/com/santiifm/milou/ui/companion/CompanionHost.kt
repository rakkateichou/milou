package com.santiifm.milou.ui.companion

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private const val TAG = "MilouCompanion"

/** The display the companion would go on now (see [pickCompanionDisplay]), or null. */
internal fun DisplayManager.companionDisplayId(ownDisplayId: Int): Int? =
    pickCompanionDisplay(displays.map { CandidateDisplay(it.displayId, it.flags, it.state) }, ownDisplayId)

/** Whether a second screen for the companion is there now, as seen from [context]'s display. */
fun hasCompanionDisplay(context: Context): Boolean {
    val displays = context.getSystemService(DisplayManager::class.java) ?: return false
    return displays.companionDisplayId(ContextCompat.getDisplayOrDefault(context).displayId) != null
}

/**
 * Milou r: shows the companion on the second screen while the activity is in front, and takes it away when it
 * isn't. Glue between the activity's lifecycle, the displays and [CompanionSwitch], which decides.
 *
 * - Start: shows it (the setting and Hide are read at once, so nothing flashes). Stop (Home, Recents, another app,
 *   sleep): dismisses it, and Cocoon's bottom screen is back. Finishing (Back out of the app): dismissed at pause,
 *   before the exit animation.
 * - Displays added, removed or changed: re-checked, so the bottom screen turned off or on is followed.
 * - The window is dismissed by the system (its display went away): shown again, a few times at most.
 *
 * [open] shows a window on a display, or returns null when it can't; its second argument is to be called when the
 * system dismisses that window.
 */
class CompanionHost internal constructor(
    private val activity: ComponentActivity,
    private val source: CompanionSource,
    private val open: (Display, onSelfDismissed: (CompanionWindow) -> Unit) -> CompanionWindow?,
) : DefaultLifecycleObserver, DisplayManager.DisplayListener {

    private val displays = activity.getSystemService(DisplayManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val switch = CompanionSwitch(open = ::openOn, now = SystemClock::uptimeMillis)

    /** The window on screen, if any. */
    val window: CompanionWindow? get() = switch.window

    private fun openOn(displayId: Int): CompanionWindow? {
        val display = displays.getDisplay(displayId) ?: return null
        return open(display) { w -> mainHandler.post { switch.onSelfDismissed(w) } }
    }

    override fun onCreate(owner: LifecycleOwner) {
        // The Settings switch and Hide, live while started. Dispatched (not Main.immediate): Hide is tapped in the
        // companion itself, which mustn't be removed while it's still handling that tap.
        activity.lifecycleScope.launch(Dispatchers.Main) {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(source.enabled, source.hidden) { enabled, hidden -> enabled to hidden }.collect { (enabled, hidden) ->
                    switch.enabled = enabled
                    switch.hidden = hidden
                    refresh()
                }
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        source.onForeground()
        switch.enabled = source.enabled.value
        switch.hidden = source.hidden.value
        displays.registerDisplayListener(this, mainHandler)
        switch.target = target()
        switch.start()
    }

    override fun onPause(owner: LifecycleOwner) {
        if (activity.isFinishing) switch.stop()
    }

    override fun onStop(owner: LifecycleOwner) {
        source.onBackground(activity.isChangingConfigurations)
        displays.unregisterDisplayListener(this)
        mainHandler.removeCallbacksAndMessages(null)
        switch.stop()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        switch.stop()
        activity.lifecycle.removeObserver(this)
    }

    override fun onDisplayAdded(displayId: Int) = refresh()

    override fun onDisplayRemoved(displayId: Int) = refresh()

    override fun onDisplayChanged(displayId: Int) = refresh()

    private fun refresh() {
        switch.target = target()
        switch.update()
    }

    private fun target(): Int? = displays.companionDisplayId(ContextCompat.getDisplayOrDefault(activity).displayId)

    companion object {
        /** Puts the companion of [vm] on the second screen for [activity]'s lifetime. Call in onCreate. */
        fun attach(activity: ComponentActivity, vm: CompanionViewModel): CompanionHost =
            install(activity, vm) { display, onSelfDismissed ->
                PresentationWindow.open(activity, display, { CompanionScreen(vm) }, onSelfDismissed)
            }

        internal fun install(
            activity: ComponentActivity,
            source: CompanionSource,
            open: (Display, (CompanionWindow) -> Unit) -> CompanionWindow?,
        ): CompanionHost = CompanionHost(activity, source, open).also { activity.lifecycle.addObserver(it) }
    }
}

/** A [CompanionPresentation] on screen. */
internal class PresentationWindow private constructor(
    private val presentation: CompanionPresentation,
) : CompanionWindow {
    override val displayId: Int = presentation.display.displayId
    private var dismissedByUs = false

    override fun dismiss() {
        dismissedByUs = true
        presentation.dismiss()
    }

    companion object {
        /** Shows the companion on [display]; null when the display is gone or won't take the window. */
        fun open(
            activity: ComponentActivity,
            display: Display,
            content: @Composable () -> Unit,
            onSelfDismissed: (CompanionWindow) -> Unit,
        ): CompanionWindow? {
            val window = PresentationWindow(CompanionPresentation(activity, display, content))
            // Delivered later, through the dialog's handler: also for our own dismiss(), which is left out.
            window.presentation.setOnDismissListener { if (!window.dismissedByUs) onSelfDismissed(window) }
            return try {
                window.presentation.show()
                window
            } catch (e: WindowManager.InvalidDisplayException) {
                Log.w(TAG, "Display ${display.displayId} is gone: ${e.message}")
                window.presentation.abandon()
                null
            } catch (e: WindowManager.BadTokenException) {
                Log.w(TAG, "Display ${display.displayId} refused the companion: ${e.message}")
                window.presentation.abandon()
                null
            }
        }
    }
}
