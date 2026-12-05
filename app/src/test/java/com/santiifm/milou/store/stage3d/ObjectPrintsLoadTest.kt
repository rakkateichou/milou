package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Loading an object's prints ([ObjectPrints.load]) against the real [TexturePool] and [PrintHolds], with strings for
 * textures and bitmaps: what the pool has is held before anything else can run, so nothing evicts it while the rest
 * are drawn (the art comes from the network meanwhile, other objects upload theirs).
 */
class ObjectPrintsLoadTest {
    private val destroyed = ArrayList<String>()
    private val pool = TexturePool<String, String>(budgetBytes = 100, destroy = { destroyed += it })
    private val sizes = HashMap<String, Long>()

    /** A stand-in for a KitObject3d: holds through [PrintHolds] as KitObject3d.attach does. */
    private inner class Obj : PrintTarget<String> {
        val holds = PrintHolds(pool)
        val shown = LinkedHashMap<String, String>()
        override fun attach(key: String) = holds.hold(key) { shown[key] = it }
    }

    /** The prints drawn for [keys]: "bmp:key", [sizes] large once uploaded. */
    private fun drawn(keys: List<String>) = keys.associateWith { "bmp:$it" }

    private fun upload(bmp: String): Pair<String, Long> {
        val key = bmp.removePrefix("bmp:")
        return "tex:$key" to sizes.getValue(key)
    }

    private val recycled = ArrayList<String>()

    private fun load(obj: Obj, keys: List<String>, meanwhile: () -> Unit = {}): List<String>? {
        var missed: List<String>? = null
        ObjectPrints.load(pool, obj, keys, ::upload, { recycled += it }) { missing, show ->
            meanwhile()
            missed = show(drawn(missing))
        }
        return missed
    }

    /** A print [key] of [bytes] in the pool that nothing holds (its object left the screen). */
    private fun left(key: String, bytes: Long) {
        sizes[key] = bytes
        pool.put(key, "tex:$key", bytes)
        pool.release(key)
    }

    @Test
    fun `an object coming back keeps its leftover prints while another object's upload fills the pool`() {
        // The pool at its budget: the object's leftovers are the least recently used, another object's on screen.
        left("a:cover", 30); left("a:grey", 30)
        sizes["b:cover"] = 40
        val b = Obj()
        load(b, listOf("b:cover"))
        assertEquals(100L, pool.usedBytes)
        sizes["a:spine"] = 10; sizes["b:back"] = 30
        val a = Obj()
        var beforeArt: Set<String>? = null
        val missed = load(a, listOf("a:cover", "a:grey", "a:spine")) {
            beforeArt = a.shown.keys.toSet()
            // While a's box art downloads, b turns round and uploads its back: the pool goes over budget.
            load(b, listOf("b:cover", "b:back"))
        }
        assertEquals("every print shown", emptyList<String>(), missed)
        assertEquals(listOf("a:cover", "a:grey", "a:spine"), a.shown.keys.toList())
        assertTrue("nothing an object shows was evicted: $destroyed", destroyed.isEmpty())
        assertTrue(listOf("a:cover", "a:grey", "a:spine").all { it in pool })
        assertEquals("the leftovers show at once, before the art", setOf("a:cover", "a:grey"), beforeArt)
    }

    @Test
    fun `the object's own uploads don't evict its leftover prints before it holds them`() {
        // The cover was evicted earlier, its grey copy is still there and the least recently used.
        left("a:grey", 40)
        sizes["b:cover"] = 60
        load(Obj(), listOf("b:cover"))
        sizes["a:cover"] = 40
        val a = Obj()
        val missed = load(a, listOf("a:cover", "a:grey"))
        assertEquals(emptyList<String>(), missed)
        assertEquals(setOf("a:cover", "a:grey"), a.shown.keys)
        assertTrue("a:grey" in pool && "tex:a:grey" !in destroyed)
        assertEquals(1, pool.refs("a:grey"))
    }

    @Test
    fun `only the prints the pool lacks are drawn, and nothing is drawn when it has them all`() {
        left("kit:floor", 10)
        sizes["a:cover"] = 10
        var asked: List<String>? = null
        val a = Obj()
        ObjectPrints.load(pool, a, listOf("a:cover", "kit:floor"), ::upload, { recycled += it }) { missing, show ->
            asked = missing
            show(drawn(missing))
        }
        assertEquals(listOf("a:cover"), asked)
        var called = false
        ObjectPrints.load(pool, Obj(), listOf("a:cover", "kit:floor"), ::upload, { recycled += it }) { _, _ -> called = true }
        assertFalse(called)
    }

    @Test
    fun `a print another object uploaded meanwhile is shown from the pool and the copy dropped`() {
        sizes["kit:data"] = 10
        val a = Obj()
        val b = Obj()
        val missed = load(a, listOf("kit:data")) { load(b, listOf("kit:data")) }
        assertEquals(emptyList<String>(), missed)
        assertEquals(listOf("bmp:kit:data"), recycled)
        assertEquals("tex:kit:data", a.shown["kit:data"])
        assertEquals(2, pool.refs("kit:data"))
    }

    @Test
    fun `a print neither drawn nor in the pool is reported, not dropped silently`() {
        val a = Obj()
        assertFalse(a.attach("a:back"))
        val missed = ObjectPrints.show(pool, a, listOf("a:back"), emptyMap<String, String>(), ::upload) { recycled += it }
        assertEquals(listOf("a:back"), missed)
    }

    @Test
    fun `an object holds each print once and lets go of it`() {
        left("a:cover", 10)
        val a = Obj()
        assertTrue(a.attach("a:cover"))
        assertTrue(a.attach("a:cover"))
        assertEquals(1, pool.refs("a:cover"))
        a.holds.release("a:cover")
        a.holds.release("a:cover")
        assertEquals(0, pool.refs("a:cover"))
        assertTrue(a.attach("a:cover"))
        a.holds.releaseAll()
        assertEquals(0, pool.refs("a:cover"))
        assertTrue(a.holds.keys.isEmpty())
    }
}
