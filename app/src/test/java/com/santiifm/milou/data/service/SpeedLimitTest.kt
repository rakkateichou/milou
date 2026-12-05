package com.santiifm.milou.data.service

import org.junit.Assert.assertEquals
import org.junit.Test

/** The speed limit setting is in KB/s, as Settings shows it; libtorrent's session limit is in bytes per second. */
class SpeedLimitTest {
    @Test
    fun `the setting's KB per second are libtorrent's bytes per second`() {
        assertEquals(278_528, SpeedLimit.torrentBytesPerSecond(272f)) // the Thor check's 272 KB/s
        assertEquals(1_024, SpeedLimit.torrentBytesPerSecond(1f))
        assertEquals(1_024_000, SpeedLimit.torrentBytesPerSecond(1000f)) // the slider's top
        assertEquals(410, SpeedLimit.torrentBytesPerSecond(0.4f))
        assertEquals("never 0, which libtorrent reads as no limit", 1, SpeedLimit.torrentBytesPerSecond(0.0001f))
    }

    @Test
    fun `no limit in the setting is no limit in libtorrent`() {
        assertEquals("the default, and the slider at 0", 0, SpeedLimit.torrentBytesPerSecond(Float.POSITIVE_INFINITY))
        assertEquals(0, SpeedLimit.torrentBytesPerSecond(0f))
        assertEquals(0, SpeedLimit.torrentBytesPerSecond(-5f))
        assertEquals(0, SpeedLimit.torrentBytesPerSecond(Float.NaN))
        assertEquals("too large for an int: as good as none", Int.MAX_VALUE, SpeedLimit.torrentBytesPerSecond(Float.MAX_VALUE))
    }

    @Test
    fun `the HTTP throttle gets the setting in MB per second, as it measures the speed`() {
        assertEquals(0.265625f, SpeedLimit.httpMbPerSecond(272f), 0f)
        assertEquals(1000f / 1024f, SpeedLimit.httpMbPerSecond(1000f), 0f)
        assertEquals(Float.POSITIVE_INFINITY, SpeedLimit.httpMbPerSecond(Float.POSITIVE_INFINITY), 0f)
        assertEquals(Float.POSITIVE_INFINITY, SpeedLimit.httpMbPerSecond(0f), 0f)
        assertEquals(Float.POSITIVE_INFINITY, SpeedLimit.httpMbPerSecond(Float.NaN), 0f)
    }
}
