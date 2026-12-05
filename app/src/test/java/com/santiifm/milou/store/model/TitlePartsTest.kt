package com.santiifm.milou.store.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitlePartsTest {
    @Test
    fun `the subtitle is what follows the first dash`() {
        val parts = TitleParts.of("The Legend of Zelda - Majora's Mask 3D")
        assertEquals("The Legend of Zelda", parts.title)
        assertEquals("Majora's Mask 3D", parts.subtitle)
        assertEquals("The Legend of Zelda: Majora's Mask 3D", parts.full)
    }

    @Test
    fun `later dashes in the subtitle read as colons`() {
        val parts = TitleParts.of("Pokemon - Mystery Dungeon - Red Rescue Team")
        assertEquals("Pokemon", parts.title)
        assertEquals("Mystery Dungeon: Red Rescue Team", parts.subtitle)
        assertEquals("Pokemon: Mystery Dungeon: Red Rescue Team", parts.full)
    }

    @Test
    fun `a title without a dash has no subtitle`() {
        for (title in listOf("Final Fantasy VII", "Spider-Man", "Ys I & II", "- Leading dash", "Trailing -")) {
            val parts = TitleParts.of(title)
            assertEquals(title, parts.title)
            assertNull(title, parts.subtitle)
            assertEquals(title, parts.full)
        }
    }
}
