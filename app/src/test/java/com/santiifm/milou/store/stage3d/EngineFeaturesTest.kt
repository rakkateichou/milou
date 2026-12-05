package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The flags the one Engine is built with, as Store3dCore gives them to Engine.Builder.feature. Filament never loads
 * here: that the Engine gets them is checked on the Thor (Store3dCore.EngineFeatures).
 */
class EngineFeaturesTest {
    @Test
    fun `renderers keep no GPU fences for FrameInfo's gpuFrameComplete, which nothing reads`() {
        val given = ArrayList<Pair<String, Boolean>>()
        Store3dCore.EngineFeatures.applyTo { name, on -> given += name to on }
        // Filament 1.75.1's name for it (libs/utils/src/FeatureFlagManager.cpp); a wrong name is ignored silently.
        assertEquals(listOf("engine.frame_info.disable_gpu_complete_metric" to true), given)
    }
}
