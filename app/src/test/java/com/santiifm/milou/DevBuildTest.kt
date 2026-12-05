package com.santiifm.milou

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The debug build is a separate app, "Milou r dev" (`com.santiifm.milou.dev`), that installs and runs next to the
 * owner's release (`com.santiifm.milou`) on the Thor. Unit tests run against the debug build's merged manifest, from
 * the module's directory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DevBuildTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `the debug build is the dev app, named after the app`() {
        assertEquals("com.santiifm.milou.dev", context.packageName)
        // "Milou r dev" today. The debug build's own app_name is the dev label, so the app's name is read from the
        // source: renaming the app in strings.xml renames the dev app too.
        val strings = File("src/main/res/values/strings.xml").readText()
        val appName = Regex("""<string name="app_name">([^<]+)</string>""").find(strings)!!.groupValues[1]
        assertEquals("$appName dev", context.applicationInfo.loadLabel(context.packageManager).toString())
    }

    @Test
    fun `every authority and permission it declares is its own, so it installs next to the release`() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS,
        )
        val authorities = info.providers.orEmpty().flatMap { it.authority.split(';') }
        assertTrue("the FileProvider at least", authorities.isNotEmpty())
        val own = "${context.packageName}."
        authorities.forEach { assertTrue("authority $it", it.startsWith(own)) }
        info.permissions.orEmpty().forEach { assertTrue("permission ${it.name}", it.name.startsWith(own)) }
    }
}
