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
import java.io.File
import java.net.JarURLConnection
import java.util.jar.JarFile

/**
 * The service's end used to cancel every download and stop the torrent session, on the main thread, each time the
 * last download ended: at least 750 ms frozen, and a download started just before it could be cancelled. Now it only
 * holds the wake lock and the notification.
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

    /**
     * The policy itself: the service's compiled code (its class and the classes Kotlin made for it) names none of the
     * classes that run downloads or the torrent session, and nothing of Hilt's (an entry point or injected field is how
     * the old service reached them). Field reflection alone would miss a call through the Application or a static.
     */
    @Test
    fun `the service's code reaches no download and no torrent session, so its end can't cancel or stop them`() {
        val forbidden = listOf(
            DownloadService::class.java, DownloadQueue::class.java, TorrentDownloadService::class.java,
            TorrentHandleRegistry::class.java, TorrentSessionKeeper::class.java, TorrentProgressBridge::class.java,
            SessionControl::class.java, com.santiifm.milou.data.repository.DownloadRepository::class.java,
        ).map { it.name.replace('.', '/') } + listOf("org/libtorrent4j/", "dagger/", "Hilt_")

        val classes = classFilesOf(DownloadForegroundService::class.java)
        assertTrue(classes.keys.toString(), "DownloadForegroundService.class" in classes)
        val found = classes.flatMap { (name, bytes) ->
            val constants = String(bytes, Charsets.ISO_8859_1)
            forbidden.filter { it in constants }.map { "$name names $it" }
        }
        assertEquals(emptyList<String>(), found)
    }

    /** The class files of [type] and of the classes nested in it (Kotlin's lambdas and companions), by name. */
    private fun classFilesOf(type: Class<*>): Map<String, ByteArray> {
        val dir = type.name.substringBeforeLast('.').replace('.', '/')
        val prefix = type.simpleName
        val url = javaClass.classLoader!!.getResource("$dir/$prefix.class") ?: error("no class file for $type")
        fun wanted(name: String) = name.endsWith(".class") && (name == "$prefix.class" || name.startsWith("$prefix$"))
        return when (url.protocol) {
            "file" -> File(url.toURI()).parentFile.listFiles()!!.filter { wanted(it.name) }.associate { it.name to it.readBytes() }
            "jar" -> (url.openConnection() as JarURLConnection).jarFile.use { jar: JarFile ->
                jar.entries().toList()
                    .filter { it.name.substringBeforeLast('/') == dir && wanted(it.name.substringAfterLast('/')) }
                    .associate { it.name.substringAfterLast('/') to jar.getInputStream(it).readBytes() }
            }
            else -> error("can't read ${url.protocol} class files")
        }
    }
}
