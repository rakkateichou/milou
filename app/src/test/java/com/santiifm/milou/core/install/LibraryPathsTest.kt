package com.santiifm.milou.core.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryPathsTest {
    @Test
    fun folderOverridesStayInsideTheLibrary() {
        assertEquals("megadrive", LibraryPaths.sanitizeFolder(" megadrive "))
        assertEquals("..x", LibraryPaths.sanitizeFolder("../x"))
        assertEquals("ab", LibraryPaths.sanitizeFolder("a/b"))
        assertEquals("", LibraryPaths.sanitizeFolder(".."))
        assertEquals("", LibraryPaths.sanitizeFolder("/"))
        assertEquals("", LibraryPaths.sanitizeFolder("   "))
        assertEquals("Mega Drive_2", LibraryPaths.sanitizeFolder("Mega Drive_2"))
    }

    @Test
    fun primaryStorageDocumentIds() {
        assertEquals("primary:ROMs", LibraryPaths.primaryDocId("/storage/emulated/0/ROMs"))
        assertEquals("primary:ROMs", LibraryPaths.primaryDocId("/storage/emulated/0/ROMs/"))
        assertEquals("primary:Games/ROMs", LibraryPaths.primaryDocId("/sdcard/Games/ROMs"))
        assertNull(LibraryPaths.primaryDocId("/storage/1234-ABCD/ROMs"))
        assertNull(LibraryPaths.primaryDocId("/storage/emulated/0"))
    }
}
