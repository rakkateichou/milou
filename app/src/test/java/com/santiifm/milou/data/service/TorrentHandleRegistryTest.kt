package com.santiifm.milou.data.service

import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The screens' view models get the registry (through DownloadService) on the main thread. Making libtorrent's
 * SessionManager loads its native library, so the registry makes it on first use, which is on the session keeper's
 * thread. This JVM has no libtorrent library: making the session here would throw.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TorrentHandleRegistryTest {
    @Test
    fun `making the registry doesn't make the session`() {
        val registry = TorrentHandleRegistry(RuntimeEnvironment.getApplication()) { error("no fetch here") }

        assertNull(registry.getCachedHandle("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"))
    }
}
