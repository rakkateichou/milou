package com.santiifm.milou.store.boot

import android.util.Log
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.service.DownloadService
import com.santiifm.milou.data.state.RescanStateHolder
import com.santiifm.milou.store.catalog.StoreGamesBuilder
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
 * 4. [StoreGamesBuilder.rebuildStale]: the store's games of every console whose catalog changed since they were
 *    built (all of them on the first start with the store tables);
 * 5. [CatalogBootstrap.scrapeUnfinished]: catalogs that aren't finished are scraped (minutes on a new install), each
 *    console's store games built after its scrape.
 *
 * Next to those, [StoreGamesBuilder.watchRescans] builds the store games again after every rescan or refresh in
 * Sources, for the rest of the process.
 *
 * It used to live in the activity's view models, so each new activity ran it again and an activity closed mid-scrape
 * cancelled the scrape. Now it runs in a scope of its own, on the main thread as before (each step moves its own work
 * to IO). A step that fails is logged and the next one still runs.
 */
@Singleton
class StartupWork internal constructor(
    private val scope: CoroutineScope,
    private val steps: List<Step>,
    /** Long-running work started next to the steps, which never waits for them. */
    private val watchers: List<Step> = emptyList(),
) {
    class Step(val name: String, val run: suspend () -> Unit)

    @Inject constructor(
        bootstrap: CatalogBootstrap,
        scanner: LibraryScanner,
        downloads: DownloadService,
        storeGames: StoreGamesBuilder,
        rescan: RescanStateHolder,
    ) : this(
        CoroutineScope(SupervisorJob() + Dispatchers.Main),
        listOf(
            Step("catalog seed") { bootstrap.seed() },
            Step("library scan") { scanner.scanAll() },
            Step("download queue") { downloads.restoreQueue() },
            Step("store games") { storeGames.rebuildStale() },
            Step("catalog scrape") { bootstrap.scrapeUnfinished() },
        ),
        listOf(Step("store games after rescans") { storeGames.watchRescans(rescan.lastRescanTime) }),
    )

    private val started = AtomicBoolean(false)

    /** Whether [start] has been called in this process. */
    val hasStarted: Boolean get() = started.get()

    /** Starts the work, the first time it is called in this process; later calls do nothing. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        for (watcher in watchers) scope.launch { runLogged(watcher) }
        scope.launch {
            for (step in steps) runLogged(step)
        }
    }

    private suspend fun runLogged(step: Step) {
        try {
            step.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Start-up step \"${step.name}\" failed: ${e.message}", e)
        }
    }

    private companion object {
        const val TAG = "StartupWork"
    }
}
