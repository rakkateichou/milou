package com.santiifm.milou.ui.companion

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.santiifm.milou.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Only a 600 ms hold acts: a tap, a slide off the button or a scroll does nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HoldButtonTest {
    @get:Rule
    val rule = createComposeRule()

    private var held = 0
    private val button get() = rule.onNodeWithTag("hold")

    private fun setButton(enabled: Boolean = true) {
        rule.setContent {
            HoldButton(
                "Hold to download",
                onHeld = { held++ },
                enabled = enabled,
                modifier = Modifier.size(240.dp, 56.dp).testTag("hold"),
            )
        }
        rule.mainClock.autoAdvance = false
    }

    @Test
    fun `a hold acts once`() {
        setButton()
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(1, held)
    }

    @Test
    fun `a short press does nothing and says to keep holding`() {
        setButton()
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(0, held)
        rule.onNodeWithText("Keep holding").assertExists()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Hold to download").assertExists()
    }

    @Test
    fun `sliding off the button cancels, however long it's held`() {
        setButton()
        button.performTouchInput {
            down(center)
        }
        rule.mainClock.advanceTimeBy(300)
        button.performTouchInput { moveTo(Offset(-200f, -200f)) }
        rule.mainClock.advanceTimeBy(1_000)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(0, held)
        rule.onNodeWithText("Keep holding").assertDoesNotExist()
    }

    @Test
    fun `a hold does what the button did when it was pressed`() {
        var target by mutableStateOf("stop A")
        val done = mutableListOf<String>()
        rule.setContent {
            val now = target
            HoldButton("Hold", onHeld = { done += now }, modifier = Modifier.size(240.dp, 56.dp).testTag("hold"))
        }
        rule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        target = "download A again" // the download finished under the thumb
        rule.mainClock.advanceTimeBy(400)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("stop A"), done)
    }

    @Test
    fun `a disabled button does nothing`() {
        setButton(enabled = false)
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(0, held)
    }

    @Test
    fun `a press that turns into a scroll cancels`() {
        rule.setContent {
            Column(Modifier.size(300.dp, 200.dp).verticalScroll(rememberScrollState()).testTag("list")) {
                HoldButton("Hold to stop", onHeld = { held++ }, modifier = Modifier.size(240.dp, 56.dp).testTag("hold"))
                Spacer(Modifier.height(600.dp))
            }
        }
        rule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(100)
        repeat(10) {
            button.performTouchInput { moveBy(Offset(0f, -10f)) }
            rule.mainClock.advanceTimeBy(16)
        }
        rule.mainClock.advanceTimeBy(1_000)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(0, held)
    }

    @Test
    fun `a tap on an icon button doesn't count as a tap on the row under it`() {
        var rowTaps = 0
        val rowPresses = mutableListOf<PressInteraction.Press>()
        val rowSource = MutableInteractionSource()
        rule.setContent {
            LaunchedEffect(rowSource) {
                rowSource.interactions.collect { if (it is PressInteraction.Press) rowPresses += it }
            }
            Box(Modifier.size(300.dp, 60.dp).clickable(rowSource, indication = null) { rowTaps++ }) {
                HoldIconButton(R.drawable.ic_download, "Hold to download", onHeld = { held++ }, modifier = Modifier.testTag("hold"))
            }
        }
        rule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(100)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(0, rowTaps)
        assertEquals(0, held)

        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(0, rowTaps)
        assertEquals(1, held)
        assertTrue("the row never looks pressed under the button", rowPresses.isEmpty())
    }
}
