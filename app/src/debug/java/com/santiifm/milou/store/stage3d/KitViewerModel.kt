package com.santiifm.milou.store.stage3d

import android.view.KeyEvent
import com.santiifm.milou.store.stage3d.kit.BackFacts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * One game of the kit viewer: [row] 0 is the top shelf; [art] a box-art thumbnail name, null for a placeholder;
 * [facts] what its back prints (null: the title only); [snap] whether libretro has an in-game screenshot under the
 * same name for the back.
 */
data class KitItem(
    val id: String,
    val title: String,
    val format: String,
    val row: Int,
    val system: String?,
    val art: String?,
    val facts: BackFacts? = null,
    val snap: Boolean = false,
)

/**
 * The in-game screenshot [item]'s back waits for: [load]'s when libretro has one, else none, at once. Named: a bare
 * `CompletableDeferred(null)` is the overload taking a parent job, a deferred that never completes.
 */
fun <T : Any> shotOf(item: KitItem, load: () -> Deferred<T?>): Deferred<T?> =
    if (item.snap) load() else CompletableDeferred(value = null)

/** Which games the viewer shows: the cases (the mockup's PSP shelf, every case format) or the cartridges. */
enum class KitSet {
    CASES, CARTS;

    val next: KitSet get() = entries[(ordinal + 1) % entries.size]
}

/**
 * What the viewer's controls change: the shelf objects' looks, which one is selected, the turntable's turn, and which
 * [set] of games is on the shelves (a change rebuilds the viewer).
 */
data class KitViewerState(
    val selected: Int,
    val looks: List<ObjLook>,
    val ttTurn: Float = 0f,
    val reduced: Boolean = false,
    val set: KitSet = KitSet.CASES,
)

/** A control of the viewer (buttons, sliders, the controller). */
sealed interface KitAction {
    /** Moves the selection by [by] (the D-pad): the old object goes back to the shelf, the new one is focused. */
    data class Move(val by: Int) : KitAction
    data class Select(val index: Int) : KitAction
    /** A: focus, then open; open closes. */
    data object Activate : KitAction
    /** B: open closes, focus unfocuses. */
    data object Back : KitAction
    /** X: spine out and back. */
    data object Spine : KitAction
    data class SetState(val state: ObjState) : KitAction
    data class SetTurn(val turn: Float) : KitAction
    /** L1 / R1: the turntable a quarter turn. */
    data class TurnTable(val by: Float) : KitAction
    data class SetTtTurn(val turn: Float) : KitAction
    data class SetProgress(val progress: Float?) : KitAction
    /** Y: no download, 0, 25, 50, 75, 100 %, no download. */
    data object StepProgress : KitAction
    /** Up / Down: the download by [by]. */
    data class NudgeProgress(val by: Float) : KitAction
    data object ToggleQueued : KitAction
    /** Spin: as the download says, forced on, forced off. */
    data object CycleSpin : KitAction
    data object ToggleReduced : KitAction
    /** L2 / R2: the cases or the cartridges. */
    data object SwitchSet : KitAction
}

/**
 * The kit viewer's state machine (pure, tested): the store's focus rules in small (one focused object, the others on
 * the shelf, rows out of focus dimmed, a focused object aimed at the middle), so the viewer exercises the same
 * changes the store will. [rows] and [centres] (stage x of each object's centre) come from the viewer's layout.
 */
class KitViewerModel(private val rows: IntArray, private val centres: FloatArray, private val stageW: Float = 833f) {
    val size: Int get() = rows.size

    fun initial(selected: Int, progress: Map<Int, Float> = emptyMap(), reduced: Boolean = false, set: KitSet = KitSet.CASES): KitViewerState =
        KitViewerState(
            selected = selected,
            looks = List(size) { i -> ObjLook(state = if (i == selected) ObjState.FOCUS else ObjState.SHELF, progress = progress[i]) },
            reduced = reduced,
            set = set,
        )

    fun reduce(s: KitViewerState, a: KitAction): KitViewerState {
        val cur = s.looks[s.selected]
        fun with(look: ObjLook) = s.copy(looks = s.looks.toMutableList().also { it[s.selected] = look })
        return when (a) {
            is KitAction.Move -> select(s, (s.selected + a.by).coerceIn(0, size - 1))
            is KitAction.Select -> select(s, a.index.coerceIn(0, size - 1))
            KitAction.Activate -> with(cur.copy(state = when (cur.state) {
                ObjState.SHELF -> ObjState.FOCUS
                ObjState.SPINE -> ObjState.SPINE_FOCUS
                ObjState.FOCUS, ObjState.SPINE_FOCUS -> ObjState.OPEN
                ObjState.OPEN -> ObjState.FOCUS
            }))
            KitAction.Back -> with(cur.copy(state = when (cur.state) {
                ObjState.OPEN -> ObjState.FOCUS
                ObjState.FOCUS -> ObjState.SHELF
                ObjState.SPINE_FOCUS -> ObjState.SPINE
                else -> cur.state
            }))
            KitAction.Spine -> with(cur.copy(state = when (cur.state) {
                ObjState.SHELF -> ObjState.SPINE
                ObjState.SPINE -> ObjState.SHELF
                ObjState.FOCUS -> ObjState.SPINE_FOCUS
                ObjState.SPINE_FOCUS -> ObjState.FOCUS
                ObjState.OPEN -> ObjState.OPEN
            }))
            is KitAction.SetState -> with(cur.copy(state = a.state))
            is KitAction.SetTurn -> with(cur.copy(turn = a.turn))
            is KitAction.TurnTable -> s.copy(ttTurn = s.ttTurn + a.by)
            is KitAction.SetTtTurn -> s.copy(ttTurn = a.turn)
            is KitAction.SetProgress -> with(cur.copy(progress = a.progress?.coerceIn(0f, 1f)))
            KitAction.StepProgress -> with(cur.copy(progress = when (val p = cur.progress) {
                null -> 0f
                else -> if (p >= 1f) null else (Math.floor(p * 4.0 + 1e-6).toFloat() + 1f) / 4f
            }))
            is KitAction.NudgeProgress -> with(cur.copy(progress = ((cur.progress ?: 0f) + a.by).coerceIn(0f, 1f)))
            KitAction.ToggleQueued -> with(cur.copy(queued = !cur.queued))
            KitAction.CycleSpin -> with(cur.copy(spin = when (cur.spin) { null -> true; true -> false; false -> null }))
            KitAction.ToggleReduced -> s.copy(reduced = !s.reduced)
            KitAction.SwitchSet -> s.copy(set = s.set.next)
        }
    }

    private fun select(s: KitViewerState, to: Int): KitViewerState {
        if (to == s.selected) return s
        val looks = s.looks.toMutableList()
        val old = looks[s.selected]
        looks[s.selected] = old.copy(state = when (old.state) {
            ObjState.FOCUS, ObjState.OPEN -> ObjState.SHELF
            ObjState.SPINE_FOCUS -> ObjState.SPINE
            else -> old.state
        })
        val new = looks[to]
        looks[to] = new.copy(state = when (new.state) {
            ObjState.SHELF -> ObjState.FOCUS
            ObjState.SPINE -> ObjState.SPINE_FOCUS
            else -> new.state
        })
        return s.copy(selected = to, looks = looks, ttTurn = 0f)
    }

    /** Object [i]'s look as the store would set it: focused ones aim at the middle, other rows are dimmed. */
    fun lookOf(s: KitViewerState, i: Int): ObjLook {
        val l = s.looks[i]
        val focused = l.state == ObjState.FOCUS || l.state == ObjState.SPINE_FOCUS || l.state == ObjState.OPEN
        return l.copy(aim = if (focused) aimFor(centres[i], stageW) else 0f, dim = rows[i] != rows[s.selected])
    }

    /** The turntable shows the selected game resting on the platter, turned by the drag, with its download. */
    fun ttLook(s: KitViewerState): ObjLook {
        val l = s.looks[s.selected]
        return ObjLook(state = ObjState.SHELF, turn = s.ttTurn, progress = l.progress, queued = l.queued, spin = l.spin)
    }

    companion object {
        /** dir-d.js: a focused object turns toward the middle of the screen, by where its centre [cx] stands. */
        fun aimFor(cx: Float, stageW: Float): Float = ((cx - stageW / 2) / (stageW / 2)).coerceIn(-1f, 1f)

        /** The controller and keyboard: the store's buttons where it has them. */
        fun keyAction(keyCode: Int): KitAction? = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> KitAction.Move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> KitAction.Move(1)
            KeyEvent.KEYCODE_DPAD_UP -> KitAction.NudgeProgress(0.05f)
            KeyEvent.KEYCODE_DPAD_DOWN -> KitAction.NudgeProgress(-0.05f)
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> KitAction.Activate
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> KitAction.Back
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_S -> KitAction.Spine
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_P -> KitAction.StepProgress
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_Q -> KitAction.TurnTable(-90f)
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_E -> KitAction.TurnTable(90f)
            KeyEvent.KEYCODE_BUTTON_SELECT -> KitAction.ToggleQueued
            KeyEvent.KEYCODE_BUTTON_START -> KitAction.CycleSpin
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_C -> KitAction.SwitchSet
            else -> null
        }
    }
}
