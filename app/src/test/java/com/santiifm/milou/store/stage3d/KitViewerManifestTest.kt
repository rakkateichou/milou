package com.santiifm.milou.store.stage3d

import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The kit viewer is in the dev build only: exported (adb starts it) without a launcher entry, declared by the debug
 * source set's manifest; upstream's main manifest, which the release builds from, doesn't have it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KitViewerManifestTest {
    private val context = RuntimeEnvironment.getApplication()
    private val viewer = "com.santiifm.milou.store.stage3d.KitViewerActivity"

    @Test
    fun `the dev build has the viewer, exported, not in the launcher`() {
        val info = context.packageManager.getActivityInfo(ComponentName(context.packageName, viewer), 0)
        assertTrue(info.exported)
        val launcher = context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0,
        )
        assertFalse(launcher.any { it.activityInfo.name == viewer })
        assertTrue("the app's own launcher entry is still there", launcher.isNotEmpty())
    }

    @Test
    fun `the release's manifest doesn't declare it`() {
        assertFalse(File("src/main/AndroidManifest.xml").readText().contains("KitViewerActivity"))
        assertTrue(File("src/debug/AndroidManifest.xml").readText().contains(viewer))
    }
}
