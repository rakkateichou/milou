package com.santiifm.milou.data.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Milou r: lets at most [limit] holders in at once, first come first served, and [limit] can change while some wait.
 *
 * DownloadService used to make a new `Semaphore` when the "concurrent downloads" setting changed. Jobs already
 * waiting kept the old one, so after 3 -> 1 the old semaphore still let 3 in, and the new one let 1 more in beside
 * them. Here a smaller limit lets nobody new in until fewer than the new limit hold a permit.
 *
 * A holder can name a group: no two holders of one group are in at once. A waiter whose group is busy doesn't hold up
 * the ones behind it.
 */
class ResizableLimiter(limit: Int) {
    private class Waiter(val group: Any?) {
        val admitted = CompletableDeferred<Unit>()
    }

    private val lock = Any()
    private var limit = limit.coerceAtLeast(1)
    private var inUse = 0
    private val busyGroups = HashSet<Any>()
    private val waiters = ArrayList<Waiter>()

    /** How many hold a permit now. */
    val holders: Int get() = synchronized(lock) { inUse }

    /** Changes the limit (at least 1). Those already in keep their permit; a larger limit lets waiters in at once. */
    fun setLimit(limit: Int) = synchronized(lock) {
        this.limit = limit.coerceAtLeast(1)
        admit()
    }

    /** Runs [block] with a permit, waiting for one (and for [group] to be free) first. */
    suspend fun <T> withPermit(group: Any? = null, block: suspend () -> T): T {
        acquire(group)
        try {
            return block()
        } finally {
            release(group)
        }
    }

    private suspend fun acquire(group: Any?) {
        val waiter = Waiter(group)
        synchronized(lock) {
            waiters += waiter
            admit()
        }
        try {
            waiter.admitted.await()
        } catch (e: CancellationException) {
            synchronized(lock) {
                // Still waiting: just leave. Let in meanwhile: give the permit back.
                if (!waiters.remove(waiter)) releaseLocked(group)
            }
            throw e
        }
    }

    private fun release(group: Any?) = synchronized(lock) { releaseLocked(group) }

    private fun releaseLocked(group: Any?) {
        inUse--
        if (group != null) busyGroups -= group
        admit()
    }

    /** Lets waiters in, oldest first, while there is room; one whose group is busy is passed over. */
    private fun admit() {
        val i = waiters.iterator()
        while (inUse < limit && i.hasNext()) {
            val waiter = i.next()
            val group = waiter.group
            if (group != null && group in busyGroups) continue
            i.remove()
            inUse++
            if (group != null) busyGroups += group
            waiter.admitted.complete(Unit)
        }
    }
}
