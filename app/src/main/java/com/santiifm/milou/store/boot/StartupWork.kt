package com.santiifm.milou.store.boot

import android.util.Log
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.service.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Milou r: the work the app does once per process when its first screen starts, whichever activity that is:
 *
 * 1. [CatalogBootstrap.seed]: bundled consoles the database doesn't have yet are added (quick, no network), so the
 *    library scan already covers them;
 * 2. [LibraryScanner.scanAll];
 * 3. [DownloadService.restoreQueue]: downloads left unfinished resume;
 * 4. [CatalogBootstrap.scrapeUnfinished]: catalogs that aren't finished are scraped (minutes on a new install).
 *
 * It used to live in the activity's view models, so each new activity ran it again and an activity closed mid-scrape
 * cancelled the scrape. Now it runs in a scope of its own, on the main thread as before (each step moves its own work
 * to IO). A step that fails is logged and the next one still runs.
 */
@Singleton
class StartupWork internal constructor(
    private val scope: CoroutineScope,
    private val steps: List<Step>,
) {
    class Step(val name: String, val run: suspend () -> Unit)

    @Inject constructor(bootstrap: CatalogBootstrap, scanner: LibraryScanner, downloads: DownloadService) : this(
        CoroutineScope(SupervisorJob() + Dispatchers.Main),
        listOf(
            Step("catalog seed") { bootstrap.seed() },
            Step("library scan") { scanner.scanAll() },
            Step("download queue") { downloads.restoreQueue() },
            Step("catalog scrape") { bootstrap.scrapeUnfinished() },
        ),
    )

    private val started = AtomicBoolean(false)

    /** Whether [start] has been called in this process. */
    val hasStarted: Boolean get() = started.get()

    /** Starts the work, the first time it is called in this process; later calls do nothing. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            for (step in steps) {
                try {
                    step.run()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Start-up step \"${step.name}\" failed: ${e.message}", e)
                }
            }
        }
    }

    private companion object {
        const val TAG = "StartupWork"
    }
}
