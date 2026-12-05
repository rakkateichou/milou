package com.santiifm.milou.store.stage3d

import kotlin.math.max
import kotlin.math.min

/** How an object is built (d-kit.js FMT `kind`): a keep case, a CD jewel case or a loose cartridge. */
enum class ObjectKind { KEEP, JEWEL, CART }

/** What a case holds (d-kit.js FMT `med`). */
enum class MediumKind { DISC, UMD, CARD, NONE }

/** The colour of a disc's data side (d-kit.js FMT `data`). */
enum class DiscData(val argb: Int) {
    BLACK(0xFF1A1A1E.toInt()), BLUE(0xFF3A4A86.toInt()), SILVER(0xFFC4C8D0.toInt()), GD(0xFF9DA3AE.toInt())
}

/**
 * One physical format of the kit (d-kit.js FMT, millimetres): its outside [w] x [h] x [d], shell colour, corner
 * radius, medium, the word printed on its spine and back, and how the box art is cropped for the medium's label
 * ([cropZoom] over CSS `cover`, [cropX] / [cropY] as background-position fractions).
 */
data class KitFormat(
    val key: String,
    val kind: ObjectKind,
    val w: Float,
    val h: Float,
    val d: Float,
    val shell: Int,
    val radius: Float,
    val medium: MediumKind,
    val discMm: Float = 0f,
    val data: DiscData = DiscData.SILVER,
    val band: String,
    val cropZoom: Float = 1f,
    val cropX: Float = 0.5f,
    val cropY: Float = 0.5f,
    val light: Boolean = false,
) {
    /** dp per mm when the object fits inside [boxW] x [boxH] dp (d-kit.js `D3.px({fit})`). */
    fun fit(boxW: Float, boxH: Float): Float = min(boxW / w, boxH / h)

    /** dp per mm for a front [heightDp] tall (d-kit.js `D3.px({h})`). */
    fun forHeight(heightDp: Float): Float = heightDp / h

    /** The object's size in dp at [px] dp per mm (d-kit.js `D3.dims`: depth at least 2.5 dp). */
    fun dims(px: Float) = Dims(w * px, h * px, max(2.5f, d * px), px)

    data class Dims(val w: Float, val h: Float, val d: Float, val px: Float)
}

/**
 * The kit's formats. This step builds keep cases with their discs; the jewel cases, the UMD and card media, PS Vita
 * and the cartridges come with the next steps of the kit (store3d-cases, store3d-carts). PSP is here for its case
 * (the 1:1 check against the mockup's PSP shelf); its UMD is not built yet, so it opens on an empty tray.
 */
object KitFormats {
    val PSP = KitFormat("PSP", ObjectKind.KEEP, 105f, 180f, 14f, 0xFF22242B.toInt(), 4f, MediumKind.UMD,
        band = "UMD", cropZoom = 1.3f, cropX = .5f, cropY = .64f)
    val PS2 = KitFormat("PS2", ObjectKind.KEEP, 135f, 190f, 14f, 0xFF0C0C0F.toInt(), 5f, MediumKind.DISC, 120f,
        DiscData.BLUE, "DVD-ROM", 1.16f, .5f, .64f)
    val GC = KitFormat("GC", ObjectKind.KEEP, 135f, 190f, 14f, 0xFF0E0E12.toInt(), 5f, MediumKind.DISC, 80f,
        DiscData.SILVER, "DISC", 1.16f, .5f, .66f)
    val GENERIC = KitFormat("X", ObjectKind.KEEP, 135f, 190f, 14f, 0xFF111114.toInt(), 5f, MediumKind.DISC, 120f,
        DiscData.SILVER, "DISC", 1.1f, .5f, .5f)

    val ALL = listOf(PSP, PS2, GC, GENERIC)

    fun of(key: String?): KitFormat = ALL.firstOrNull { it.key == key } ?: GENERIC
}
