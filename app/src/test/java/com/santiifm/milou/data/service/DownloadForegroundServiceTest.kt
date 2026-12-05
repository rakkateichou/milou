package com.santiifm.milou.data.service

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

/**
 * The service's end used to cancel every download and stop the torrent session, on the main thread, each time the
 * last download ended: at least 750 ms frozen, and a download started just before it could be cancelled. Now it only
 * holds the wake lock and the notification. It is made here without the app's object graph (the tests' application
 * isn't Hilt's), so it has no way to reach a download or the session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadForegroundServiceTest {
    @Test
    fun `the service keeps the CPU awake while it runs and only lets go of that when it ends`() {
        val service = Robolectric.buildService(DownloadForegroundService::class.java).create()
        val wakeLock = ShadowPowerManager.getLatestWakeLock()
        assertTrue(wakeLock.isHeld)
        assertEquals("milou:DownloadWakeLock", shadowOf(wakeLock).tag)

        service.get().onStartCommand(Intent(DownloadForegroundService.ACTION_START_SERVICE), 0, 1)
        assertNotNull(shadowOf(service.get()).lastForegroundNotification)

        service.get().onStartCommand(Intent(DownloadForegroundService.ACTION_STOP_SERVICE), 0, 2)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)

        service.destroy()
        assertFalse(wakeLock.isHeld)
    }
}
