package com.santiifm.milou.core.browse

import com.santiifm.milou.core.naming.RomFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseQueryTest {
    @Test
    fun `search words match word prefixes in any order`() {
        assertEquals("zel* oca*", BrowseQuery.ftsMatch("  Zel   oca "))
        // FTS syntax characters from the search box can't break the query.
        assertEquals("mario* luigi*", BrowseQuery.ftsMatch("Mario & \"Luigi*"))
        assertEquals("pokémon*", BrowseQuery.ftsMatch("Pokémon"))
        assertNull(BrowseQuery.ftsMatch(" - "))
    }

    @Test
    fun `default spec hides bad dumps and non-games only`() {
        val q = BrowseQuery.page(FilterSpec(), 50, 100)
        assertEquals(
            "SELECT df.*, (${BrowseQuery.IN_LIBRARY_SQL}) AS inLibrary FROM downloadable_files df " +
                "WHERE (df.flags & ?) = 0 " +
                "ORDER BY df.title COLLATE NOCASE ASC, df.regionRank ASC, df.fileName COLLATE NOCASE ASC LIMIT ? OFFSET ?",
            q.sql,
        )
        assertEquals(listOf<Any>(RomFlags.BAD_DUMP or RomFlags.NOT_A_GAME, 50, 100), q.args)
    }

    @Test
    fun `every filter adds its clause and arguments in order`() {
        val spec = FilterSpec(
            query = "final fan",
            consoleIds = setOf("sony_playstation", "sony_playstation_2"),
            regions = setOf("Europe"),
            languages = setOf("En", "Fr"),
            hiddenFlags = RomFlags.PRERELEASE,
            sources = setOf(SourceKind.GAME),
            minSize = 1_000L,
            maxSize = 2_000_000L,
            library = LibraryState.NOT_IN_LIBRARY,
            sort = SortField.SIZE,
            ascending = false,
        )
        val args = mutableListOf<Any>()
        val where = BrowseQuery.where(spec, args)
        assertEquals(
            "WHERE df.id IN (SELECT docid FROM downloadable_files_fts WHERE downloadable_files_fts MATCH ?) " +
                "AND df.consoleId IN (?,?) " +
                "AND (df.regions LIKE ? OR df.regions LIKE ?) " +
                "AND (df.languages LIKE ? OR df.languages LIKE ?) " +
                "AND (df.flags & ?) = 0 " +
                "AND df.contentType IN (?) " +
                "AND df.fileSize >= ? AND df.fileSize <= ? " +
                "AND NOT ${BrowseQuery.IN_LIBRARY_SQL}",
            where,
        )
        assertEquals(
            listOf<Any>(
                "final* fan*", "sony_playstation", "sony_playstation_2", "%|Europe|%", "%|World|%",
                "%|En|%", "%|Fr|%", RomFlags.PRERELEASE, "GAME", 1_000L, 2_000_000L,
            ),
            args,
        )
        assertEquals("ORDER BY df.fileSize DESC, df.title COLLATE NOCASE ASC", BrowseQuery.orderBy(spec))
        assertEquals(where.count { it == '?' }, args.size)
    }

    @Test
    fun `showing everything has no where clause`() {
        assertEquals("", BrowseQuery.where(FilterSpec(hiddenFlags = 0), mutableListOf()))
        assertEquals("SELECT COUNT(*) FROM downloadable_files df", BrowseQuery.count(FilterSpec(hiddenFlags = 0)).sql)
    }

    @Test
    fun `in library filter`() {
        val where = BrowseQuery.where(FilterSpec(hiddenFlags = 0, library = LibraryState.IN_LIBRARY), mutableListOf())
        assertEquals("WHERE ${BrowseQuery.IN_LIBRARY_SQL}", where)
    }

    @Test
    fun `sort orders`() {
        assertEquals("ORDER BY df.id DESC", BrowseQuery.orderBy(FilterSpec(sort = SortField.ADDED, ascending = false)))
        assertTrue(BrowseQuery.orderBy(FilterSpec(sort = SortField.REGION)).startsWith("ORDER BY df.regionRank ASC, df.title"))
    }

    @Test
    fun `console counts ignore the console filter`() {
        val q = BrowseQuery.consoleCounts(FilterSpec(consoleIds = setOf("sega_cd"), query = "sonic"))
        assertFalse(q.sql.contains("consoleId IN"))
        assertEquals(listOf<Any>("sonic*", FilterSpec.DEFAULT_HIDDEN_FLAGS), q.args)
        assertTrue(q.sql.endsWith("GROUP BY df.consoleId"))
    }

    @Test
    fun `active filter count`() {
        assertEquals(0, FilterSpec(query = "x", sort = SortField.SIZE).activeCount)
        assertEquals(3, FilterSpec(regions = setOf("USA"), hiddenFlags = 0, maxSize = 5).activeCount)
    }

    @Test
    fun `Select cycles name, size and region only`() {
        assertEquals(SortField.SIZE, SortField.next(SortField.NAME))
        assertEquals(SortField.REGION, SortField.next(SortField.SIZE))
        assertEquals(SortField.NAME, SortField.next(SortField.REGION))
        // A saved "catalog order" sort (no longer offered) moves on to name.
        assertEquals(SortField.NAME, SortField.next(SortField.ADDED))
        assertFalse(SortField.ADDED in SortField.offered)
    }
}
