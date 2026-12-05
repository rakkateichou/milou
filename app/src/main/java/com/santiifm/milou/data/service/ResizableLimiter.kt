package com.santiifm.milou.data.service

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
 *
 * "First come" is the order of [enter] calls. The download queue takes its place when a download is started, not
 * once the download's job runs: jobs sent to a pool of threads run in any order, so two downloads started one after
 * the other could otherwise swap places.
 */
class ResizableLimiter(limit: Int) {
    /** A place in line, taken by [enter]. [await] waits for its turn; [close] leaves the line or gives the permit back. */
    inner class Pass internal constructor(internal val group: Any?) {
        internal val admitted = CompletableDeferred<Unit>()
        private var closed = false

        /** Waits until this pass is let in. Cancelling the wait doesn't [close] it. */
        suspend fun await() = admitted.await()

        /**
         * Done with it: still waiting, it leaves the line; let in (also when it was let in and then cancelled before
         * it noticed), it gives the permit back. Only the first call does anything.
         */
        fun close() = synchronized(lock) {
            if (closed) return@synchronized
            closed = true
            if (!waiters.remove(this)) releaseLocked(group)
        }
    }

    private val lock = Any()
    private var limit = limit.coerceAtLeast(1)
    private var inUse = 0
    private val busyGroups = HashSet<Any>()
    private val waiters = ArrayList<Pass>()

    /** How many hold a permit now. */
    val holders: Int get() = synchronized(lock) { inUse }

    /** Changes the limit (at least 1). Those already in keep their permit; a larger limit lets waiters in at once. */
    fun setLimit(limit: Int) = synchronized(lock) {
        this.limit = limit.coerceAtLeast(1)
        admit()
    }

    /** Takes a place in line now, without waiting (it may be let in at once). The caller must [Pass.close] it. */
    fun enter(group: Any? = null): Pass = synchronized(lock) {
        Pass(group).also {
            waiters += it
            admit()
        }
    }

    /** Runs [block] with a permit, waiting for one (and for [group] to be free) first. */
    suspend fun <T> withPermit(group: Any? = null, block: suspend () -> T): T {
        val pass = enter(group)
        try {
            pass.await()
            return block()
        } finally {
            pass.close()
        }
    }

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
