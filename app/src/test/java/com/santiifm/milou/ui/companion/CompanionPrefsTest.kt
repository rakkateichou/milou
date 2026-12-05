package com.santiifm.milou.ui.companion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompanionPrefsTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `on unless switched off`() {
        assertTrue(CompanionPrefs(context).enabled.value)
    }

    @Test
    fun `the switch takes effect at once and is kept`() {
        val prefs = CompanionPrefs(context)
        prefs.setEnabled(false)
        assertFalse("the window follows the flow right away", prefs.enabled.value)
        assertFalse("read back by the next start", CompanionPrefs(context).enabled.value)
        prefs.setEnabled(true)
        assertTrue(CompanionPrefs(context).enabled.value)
    }
}
