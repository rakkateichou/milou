package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The CSS-stage camera: the frustum and look-at a [ScreenRenderer] gives Filament put a stage point at z = 0 on the
 * screen 1:1 in dp (the mockup's layout holds as is), and a point at depth z where CSS's perspective puts it.
 */
class CameraTest {

    private val top = CssStage(833f, 468f, 1000f, 0.5f, 0.3f)
    private val turntable = CssStage(212f, 234f, 700f, 0.5f, 0.24f)

    /** Stage point -> world -> clip -> NDC -> screen dp (y down), as the GPU does with the camera's matrices. */
    private fun screenOf(stage: CssStage, x: Float, y: Float, z: Float): P2 {
        val w = CssStage.world(x, y, z)
        val clip = (stage.projection() * stage.view()).apply(w.x, w.y, w.z)
        val nx = clip[0] / clip[3]; val ny = clip[1] / clip[3]
        return P2((nx + 1f) / 2f * stage.widthDp, (1f - ny) / 2f * stage.heightDp)
    }

    private fun assertNear(expected: P2, actual: P2, tol: Float = 0.02f) {
        assertEquals("x", expected.x, actual.x, tol)
        assertEquals("y", expected.y, actual.y, tol)
    }

    @Test
    fun `a point on the stage plane lands on its own dp`() {
        for (s in listOf(top, turntable)) {
            for ((x, y) in listOf(0f to 0f, s.widthDp to s.heightDp, 36f to 228f, 106f to 197f, s.ox to s.oy, 700f to 40f)) {
                assertNear(P2(x, y), screenOf(s, x, y, 0f))
            }
        }
    }

    @Test
    fun `a point in front of or behind the plane scales about the perspective origin as in CSS`() {
        for (s in listOf(top, turntable)) {
            for (z in listOf(20.7f, -32f, 60f, 120f)) {
                for ((x, y) in listOf(36f to 228f, 106f to 197f, 500f to 100f)) {
                    assertNear(s.cssProject(x, y, z), screenOf(s, x, y, z))
                }
            }
        }
    }

    @Test
    fun `the eye is the perspective's distance in front of the origin`() {
        assertEquals(1000f, top.eye().z)
        assertEquals(416.5f, top.eye().x, 1e-4f)
        assertEquals(-140.4f, top.eye().y, 1e-3f)
        // An object on the top shelf standing near the plank's front (z = 20.7): about 2% larger, as in the shot.
        val p0 = top.cssProject(36f, 228f, 20.7f)
        val p1 = top.cssProject(36f + 95.33f, 228f, 20.7f)
        assertEquals(97.35f, p1.x - p0.x, 0.05f)
    }
}
