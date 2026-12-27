package com.zetilace.gallery.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class UserPlacesTest {
    private val places = listOf(FolderRef("a", "x/\u00e9"), FolderRef("b", ""))

    /** The same bytes are used by a test in `wire.rs`. */
    private val bytes = "020000000100610400782fc3a90100620000".hexToByteArray()

    @Test
    fun `places match Rust`() {
        assertArrayEquals(bytes, writePlaces(places))
        assertEquals(places, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).readPlaces())
    }

    @Test
    fun `pinned folders come before hidden ones`() {
        val none = ByteArray(4)
        assertEquals(FolderMarks(places, emptySet()), readFolderMarks(bytes + none))
        assertEquals(FolderMarks(emptyList(), places.toSet()), readFolderMarks(none + bytes))
    }
}
