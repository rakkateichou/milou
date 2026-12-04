package com.santiifm.milou.core.browse

import com.santiifm.milou.core.naming.RomFlags
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterSpecCodecTest {
    @Test
    fun `round trip keeps every field`() {
        val spec = FilterSpec(
            query = "final fantasy",
            consoleIds = setOf("sony_playstation", "sega_cd"),
            regions = setOf("USA", "Europe"),
            languages = setOf("En"),
            hiddenFlags = RomFlags.PRERELEASE or RomFlags.HACK,
            sources = setOf(SourceKind.GAME, SourceKind.RETROACHIEVEMENTS),
            minSize = 10L,
            maxSize = 1_000_000_000L,
            library = LibraryState.NOT_IN_LIBRARY,
            sort = SortField.ADDED,
            ascending = false,
        )
        assertEquals(spec, FilterSpecCodec.decode(FilterSpecCodec.encode(spec)))
        assertEquals(FilterSpec(), FilterSpecCodec.decode(FilterSpecCodec.encode(FilterSpec())))
    }

    @Test
    fun `garbage and missing keys fall back to defaults`() {
        assertEquals(FilterSpec(), FilterSpecCodec.decode(null))
        assertEquals(FilterSpec(), FilterSpecCodec.decode("nonsense"))
        assertEquals(
            FilterSpec(sort = SortField.SIZE),
            FilterSpecCodec.decode("sort=SIZE\nlibrary=SOMETHING_NEW\nhidden=abc\nfuture=1"),
        )
    }

    @Test
    fun `newlines in the query cannot break the format`() {
        assertEquals("a b", FilterSpecCodec.decode(FilterSpecCodec.encode(FilterSpec(query = "a\nb"))).query)
    }
}
