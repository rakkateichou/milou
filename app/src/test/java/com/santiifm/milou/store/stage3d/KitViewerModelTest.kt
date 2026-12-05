package com.santiifm.milou.store.stage3d

import android.view.KeyEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The kit viewer's controls (debug build): the store's focus rules in small. */
class KitViewerModelTest {
    // Two rows: three objects on the top shelf, two under it.
    private val model = KitViewerModel(intArrayOf(0, 0, 0, 1, 1), floatArrayOf(76f, 416.5f, 757f, 84f, 200f))
    private val s0 = model.initial(selected = 1, progress = mapOf(2 to 0.62f))

    private fun KitViewerState.states() = looks.map { it.state }

    @Test
    fun `it starts with the selected object focused and the others on the shelf`() {
        assertEquals(listOf(ObjState.SHELF, ObjState.FOCUS, ObjState.SHELF, ObjState.SHELF, ObjState.SHELF), s0.states())
        assertEquals(0.62f, s0.looks[2].progress)
    }

    @Test
    fun `moving the selection unfocuses and closes the old object and focuses the new one`() {
        val open = model.reduce(s0, KitAction.Activate)
        assertEquals(ObjState.OPEN, open.looks[1].state)
        val moved = model.reduce(open.copy(ttTurn = 90f), KitAction.Move(1))
        assertEquals(2, moved.selected)
        assertEquals(ObjState.SHELF, moved.looks[1].state)
        assertEquals(ObjState.FOCUS, moved.looks[2].state)
        assertEquals("the turntable shows the new game from the front", 0f, moved.ttTurn)
        // A spine-out object keeps its spine out.
        val spine = model.reduce(moved, KitAction.Spine)
        assertEquals(ObjState.SPINE_FOCUS, spine.looks[2].state)
        assertEquals(ObjState.SPINE, model.reduce(spine, KitAction.Move(-1)).looks[2].state)
    }

    @Test
    fun `the selection stops at the ends`() {
        assertEquals(4, model.reduce(s0, KitAction.Move(10)).selected)
        assertEquals(0, model.reduce(model.reduce(s0, KitAction.Move(-1)), KitAction.Move(-1)).selected)
        assertEquals(s0, model.reduce(s0, KitAction.Select(1)))
    }

    @Test
    fun `A focuses and opens, B closes and unfocuses, X turns the spine out`() {
        var s = model.reduce(s0, KitAction.Back)
        assertEquals(ObjState.SHELF, s.looks[1].state)
        s = model.reduce(s, KitAction.Activate); assertEquals(ObjState.FOCUS, s.looks[1].state)
        s = model.reduce(s, KitAction.Activate); assertEquals(ObjState.OPEN, s.looks[1].state)
        s = model.reduce(s, KitAction.Activate); assertEquals(ObjState.FOCUS, s.looks[1].state)
        s = model.reduce(s, KitAction.Spine); assertEquals(ObjState.SPINE_FOCUS, s.looks[1].state)
        s = model.reduce(s, KitAction.Activate); assertEquals(ObjState.OPEN, s.looks[1].state)
        s = model.reduce(s, KitAction.Back); assertEquals(ObjState.FOCUS, s.looks[1].state)
        s = model.reduce(s, KitAction.Back); assertEquals(ObjState.SHELF, s.looks[1].state)
        s = model.reduce(s, KitAction.Spine); assertEquals(ObjState.SPINE, s.looks[1].state)
    }

    @Test
    fun `Y steps the download through its quarters and off`() {
        var s = s0
        val seen = ArrayList<Float?>()
        repeat(6) { s = model.reduce(s, KitAction.StepProgress); seen += s.looks[1].progress }
        assertEquals(listOf(0f, 0.25f, 0.5f, 0.75f, 1f, null), seen)
        s = model.reduce(model.reduce(s0, KitAction.SetProgress(0.62f)), KitAction.StepProgress)
        assertEquals(0.75f, s.looks[1].progress)
        assertEquals(1f, model.reduce(s, KitAction.NudgeProgress(0.5f)).looks[1].progress)
    }

    @Test
    fun `queued, spin and reduced motion toggle`() {
        val q = model.reduce(s0, KitAction.ToggleQueued)
        assertTrue(q.looks[1].queued)
        val spins = generateSequence(s0) { model.reduce(it, KitAction.CycleSpin) }.take(4).map { it.looks[1].spin }.toList()
        assertEquals(listOf(null, true, false, null), spins)
        assertTrue(model.reduce(s0, KitAction.ToggleReduced).reduced)
    }

    @Test
    fun `a focused object aims at the middle and the other row is dimmed`() {
        val s = model.reduce(s0, KitAction.Move(1))
        assertEquals(KitViewerModel.aimFor(757f, 833f), model.lookOf(s, 2).aim)
        assertEquals((757f - 416.5f) / 416.5f, model.lookOf(s, 2).aim, 1e-5f)
        assertEquals("unfocused: no aim", 0f, model.lookOf(s, 0).aim)
        assertEquals(false, model.lookOf(s, 0).dim)
        assertEquals(true, model.lookOf(s, 3).dim)
        assertEquals(-1f, KitViewerModel.aimFor(-50f, 833f))
    }

    @Test
    fun `the turntable shows the selected game on the shelf state, turned, with its download`() {
        val s = model.reduce(model.reduce(s0, KitAction.Move(1)), KitAction.TurnTable(90f))
        val tt = model.ttLook(s)
        assertEquals(ObjState.SHELF, tt.state)
        assertEquals(90f, tt.turn)
        assertEquals(0.62f, tt.progress)
    }

    @Test
    fun `the controller's buttons`() {
        assertEquals(KitAction.Move(1), KitViewerModel.keyAction(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(KitAction.Move(-1), KitViewerModel.keyAction(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(KitAction.Activate, KitViewerModel.keyAction(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(KitAction.Back, KitViewerModel.keyAction(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(KitAction.Spine, KitViewerModel.keyAction(KeyEvent.KEYCODE_BUTTON_X))
        assertEquals(KitAction.StepProgress, KitViewerModel.keyAction(KeyEvent.KEYCODE_BUTTON_Y))
        assertEquals(KitAction.TurnTable(90f), KitViewerModel.keyAction(KeyEvent.KEYCODE_BUTTON_R1))
        assertNull("Back still leaves the viewer", KitViewerModel.keyAction(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun `L2 and R2 switch between the cases and the cartridges, keeping the rest`() {
        assertEquals(KitSet.CASES, s0.set)
        val carts = model.reduce(s0, KitAction.SwitchSet)
        assertEquals(KitSet.CARTS, carts.set)
        assertEquals(s0.copy(set = KitSet.CARTS), carts)
        assertEquals(KitSet.CASES, model.reduce(carts, KitAction.SwitchSet).set)
        assertEquals(KitSet.CARTS, model.initial(0, set = KitSet.CARTS).set)
        for (k in listOf(KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_C)) {
            assertEquals(KitAction.SwitchSet, KitViewerModel.keyAction(k))
        }
    }

    /**
     * The Thor's turntable showed no prints: a back waits for its screenshot, and a game without one waited on
     * `CompletableDeferred(null)`, the overload taking a parent job, which never completes.
     */
    @Test
    fun `a game without a screenshot draws its back at once`() {
        val item = KitItem("psp-5", "Crisis Core", "PSP", 0, "Sony - PlayStation Portable", "Crisis Core (USA)")
        val shot = shotOf<Any>(item) { error("libretro has no screenshot for it: nothing to load") }
        assertTrue(shot.isCompleted)
        assertNull(runBlocking { shot.await() })
    }
}
