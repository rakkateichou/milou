package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The finishes' PBR inputs: paper and plastic are dielectric; a disc's data side shows its printed sheen. */
class FinishTest {
    @Test
    fun `a disc's data side is part metal, so its printed sheen shows and the soft box glints on it`() {
        val f = Store3dCore.Finish.DISC_DATA
        assertTrue("not all metal: a dark room would hide the sheen", f.metallic in 0.2f..0.6f)
        assertTrue("smoother than any print or plastic", Store3dCore.Finish.entries.filter { it != f }.all { it.roughness > f.roughness })
    }

    @Test
    fun `prints and plastic are not metal`() {
        for (f in listOf(Store3dCore.Finish.MATTE_PRINT, Store3dCore.Finish.GLOSSY_SLEEVE, Store3dCore.Finish.PLASTIC)) {
            assertEquals(0f, f.metallic, 0f)
        }
        assertTrue(Store3dCore.Finish.MATTE_PRINT.roughness > Store3dCore.Finish.GLOSSY_SLEEVE.roughness)
    }
}
