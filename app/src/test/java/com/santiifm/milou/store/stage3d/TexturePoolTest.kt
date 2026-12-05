package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The print pool: a budget, least recently used out first, never a print an object still shows. */
class TexturePoolTest {
    private val destroyed = ArrayList<String>()
    private val pool = TexturePool<String, String>(budgetBytes = 100, destroy = { destroyed += it })

    private fun add(key: String, bytes: Long, keep: Boolean = false) {
        pool.put(key, "tex:$key", bytes)
        if (!keep) pool.release(key)
    }

    @Test
    fun `over budget, the least recently used unused print goes first`() {
        add("a", 40); add("b", 40)
        assertTrue(destroyed.isEmpty())
        add("c", 40)
        assertEquals(listOf("tex:a"), destroyed)
        assertEquals(80L, pool.usedBytes)
        assertFalse("a" in pool)
        assertTrue("b" in pool && "c" in pool)
    }

    @Test
    fun `using a print makes it recent`() {
        add("a", 40); add("b", 40)
        pool.peek("a")
        add("c", 40)
        assertEquals(listOf("tex:b"), destroyed)
    }

    @Test
    fun `a print an object shows is never evicted, it goes once released`() {
        add("a", 40, keep = true); add("b", 40, keep = true)
        add("c", 40, keep = true)
        assertTrue("over budget while all are on screen", destroyed.isEmpty())
        assertEquals(120L, pool.usedBytes)
        pool.release("a")
        assertEquals(listOf("tex:a"), destroyed)
        assertEquals(80L, pool.usedBytes)
    }

    @Test
    fun `acquire counts references and makes a print only once`() {
        var made = 0
        val t1 = pool.acquire("a") { made++; "tex:a" to 10L }
        val t2 = pool.acquire("a") { made++; "other" to 10L }
        assertSame(t1, t2)
        assertEquals(1, made)
        assertEquals(2, pool.refs("a"))
        pool.release("a"); pool.release("a"); pool.release("a")
        assertEquals("no negative counts", 0, pool.refs("a"))
        assertEquals("under budget: kept for later", "tex:a", pool.peek("a"))
    }

    @Test
    fun `clear frees everything`() {
        add("a", 10); add("b", 10, keep = true)
        pool.clear()
        assertEquals(setOf("tex:a", "tex:b"), destroyed.toSet())
        assertEquals(0L, pool.usedBytes)
        assertNull(pool.peek("a"))
    }

    @Test
    fun `a print's bytes count its mip chain`() {
        assertEquals(256L * 256 * 4 * 4 / 3, TexturePool.bytesOf(256, 256))
        assertEquals(64L * 32 * 4, TexturePool.bytesOf(64, 32, mipmapped = false))
        assertEquals(96L * 1024 * 1024, TexturePool.DEFAULT_BUDGET)
    }
}
