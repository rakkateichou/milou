package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertTrue
import org.junit.Test

/** The flags the one Engine is built with (Filament never loads here: only the list is checked). */
class EngineFeaturesTest {
    @Test
    fun `renderers keep no GPU fences for FrameInfo's gpuFrameComplete, which nothing reads`() {
        // Filament 1.75.1's name for it (libs/utils/src/FeatureFlagManager.cpp); a wrong name is ignored silently.
        assertTrue("engine.frame_info.disable_gpu_complete_metric" in Store3dCore.EngineFeatures.ON)
    }
}
