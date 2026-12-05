package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * A screen's SwapChain holds a reference to its surface's native window and gives it back only after the SwapChain is
 * destroyed and the driver has caught up: Filament 1.75.1 never gave it back, which kept a fence fd open per surface.
 */
class WindowSwapChainTest {
    private val log = ArrayList<String>()
    private var nextWindow = 100L
    private val held = LinkedHashMap<Long, Int>() // window -> references this side took and hasn't given back
    private var failCreate = false

    private val chains = WindowSwapChain<String, String>(
        acquire = { surface ->
            val w = nextWindow++
            held[w] = (held[w] ?: 0) + 1
            log += "acquire $surface -> $w"
            w
        },
        create = { w ->
            log += "create $w"
            if (failCreate) throw IllegalStateException("Couldn't create SwapChain")
            "sc$w"
        },
        destroy = { log += "destroy $it" },
        flush = { log += "flush" },
        release = { w ->
            log += "release $w"
            held[w] = (held[w] ?: 0) - 1
        },
        releaseSurface = { log += "release surface $it" },
    )

    private fun leaked() = held.filterValues { it != 0 }

    @Test
    fun `a surface's window is given back once its SwapChain is destroyed and the driver has run that`() {
        assertEquals("sc100", chains.attach("top"))
        assertEquals("sc100", chains.current)
        chains.detach()
        assertEquals(listOf("acquire top -> 100", "create 100", "destroy sc100", "flush", "release 100"), log)
        assertNull(chains.current)
        assertEquals(emptyMap<Long, Int>(), leaked())
    }

    @Test
    fun `a new surface replaces the old SwapChain and gives the old window back first`() {
        chains.attach("texture") // a TextureView's first size
        chains.attach("texture") // resized: the same Surface, a new SwapChain (UiHelper.onNativeWindowChanged)
        assertEquals(
            listOf("acquire texture -> 100", "create 100", "destroy sc100", "flush", "release 100",
                "acquire texture -> 101", "create 101"),
            log,
        )
        assertEquals(mapOf(101L to 1), leaked())
        chains.detach()
        assertEquals(emptyMap<Long, Int>(), leaked())
    }

    @Test
    fun `twenty viewer lifetimes hold no window afterwards`() {
        repeat(20) {
            chains.attach("surface $it")
            chains.detach() // surfaceDestroyed
            chains.detach() // then ScreenRenderer.destroy(): nothing left to give back
        }
        assertEquals(emptyMap<Long, Int>(), leaked())
        assertEquals(20, log.count { it.startsWith("release") })
    }

    @Test
    fun `a TextureView's Surface, which UiHelper leaves when detached first, is released when the screen closes`() {
        chains.attach("texture", releaseAtClose = true)
        chains.attach("texture", releaseAtClose = true) // resized: still in use, not released
        assertEquals(0, log.count { it.startsWith("release surface") })
        chains.close() // ScreenRenderer.destroy(), after UiHelper.detach()
        assertEquals(listOf("destroy sc101", "flush", "release 101", "release surface texture"), log.takeLast(4))
        chains.close()
        assertEquals("once", 1, log.count { it.startsWith("release surface") })
        assertEquals(emptyMap<Long, Int>(), leaked())
    }

    @Test
    fun `a SurfaceView's Surface is the view's own, so closing the screen leaves it`() {
        chains.attach("surface view")
        chains.detach() // surfaceDestroyed
        chains.close()
        assertEquals(0, log.count { it.startsWith("release surface") })
        assertEquals(emptyMap<Long, Int>(), leaked())
    }

    @Test
    fun `detach without a SwapChain does nothing`() {
        chains.detach()
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun `a SwapChain that can't be made gives its window back after the driver has caught up`() {
        failCreate = true
        val e = assertThrows(IllegalStateException::class.java) { chains.attach("top") }
        assertEquals("Couldn't create SwapChain", e.message)
        assertEquals(listOf("acquire top -> 100", "create 100", "flush", "release 100"), log)
        assertNull(chains.current)
        assertEquals(emptyMap<Long, Int>(), leaked())
        chains.detach()
        assertEquals("nothing to destroy", 4, log.size)
    }

    @Test
    fun `a released surface has no window, so nothing is made and nothing given back`() {
        val noWindow = WindowSwapChain<String, String>(
            acquire = { 0L },
            create = { log += "create"; "sc" },
            destroy = { log += "destroy" },
            flush = { log += "flush" },
            release = { log += "release" },
        )
        assertThrows(IllegalArgumentException::class.java) { noWindow.attach("gone") }
        assertNull(noWindow.current)
        noWindow.detach()
        assertEquals(emptyList<String>(), log)
    }
}
