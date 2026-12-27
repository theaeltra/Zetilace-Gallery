package com.zetilace.gallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumListTest {
    /** The same bytes are produced by a test in `wire.rs`. */
    @Test
    fun `layout matches Rust`() {
        val cover = "050000000000000000f1536500000000" + "0".repeat(32)
        val list = readAlbums("010001006102002f6101000000${cover}010000000400782fc3a9".hexToByteArray())
        assertEquals(listOf(Album(FolderRef("a", "x/é"), 1)), list.albums)
        assertEquals("é", list.albums[0].folder.name)
        assertEquals(mapOf("a" to "/a"), list.roots)
        assertEquals(5L, list.covers.id(0))
        assertEquals(1_700_000_000L, list.covers.modifiedS(0))
    }

    @Test
    fun `an empty library has no albums`() {
        assertTrue(readAlbums(ByteArray(6)).albums.isEmpty())
    }
}
