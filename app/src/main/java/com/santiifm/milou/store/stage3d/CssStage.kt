package com.santiifm.milou.store.stage3d

/**
 * A CSS 3D stage (dir-d.css `.d-stage`: `perspective: 1000px; perspective-origin: 50% 30%`) as a camera: the eye
 * [perspective] dp in front of the z = 0 plane, straight in front of the perspective origin, with an off-axis
 * frustum over the whole stage. A stage point (x, y) at z = 0 lands on screen at (x, y) dp, exactly as in the
 * mockup, and a point at depth z scales by perspective / (perspective - z) about the origin, as CSS does.
 *
 * World = stage with y flipped: the stage's (x, y, z), y down, is the world's (x, -y, z), y up.
 *
 * Top screen: 833 x 468 dp, perspective 1000, origin 50% 30% (the shelves). Bottom turntable: 212 x 234 dp,
 * perspective 700, origin 50% 24%.
 */
data class CssStage(
    val widthDp: Float,
    val heightDp: Float,
    val perspective: Float = 1000f,
    val originX: Float = 0.5f,
    val originY: Float = 0.3f,
) {
    val ox: Float get() = widthDp * originX
    val oy: Float get() = heightDp * originY

    /** Frustum planes at [near] for `Camera.setProjection(PERSPECTIVE, left, right, bottom, top, near, far)`. */
    fun frustum(near: Double = NEAR, far: Double = FAR): DoubleArray {
        val k = near / perspective
        return doubleArrayOf(-ox * k, (widthDp - ox) * k, -(heightDp - oy) * k, oy * k, near, far)
    }

    /** Eye, centre and up for `Camera.lookAt`. */
    fun eye() = V3(ox, -oy, perspective)
    fun center() = V3(ox, -oy, 0f)
    fun up() = V3(0f, 1f, 0f)

    fun projection(): Mat4 = frustum().let { Mat4.frustum(it[0], it[1], it[2], it[3], it[4], it[5]) }
    fun view(): Mat4 = Mat4.lookAt(eye(), center(), up())

    /** Where a stage point (CSS: x right, y down, z toward the viewer) shows on screen, in stage dp (CSS's formula). */
    fun cssProject(x: Float, y: Float, z: Float): P2 {
        val s = perspective / (perspective - z)
        return P2(ox + (x - ox) * s, oy + (y - oy) * s)
    }

    companion object {
        const val NEAR = 20.0
        const val FAR = 6000.0

        /** The world point of a stage point. */
        fun world(x: Float, y: Float, z: Float) = V3(x, -y, z)
    }
}
