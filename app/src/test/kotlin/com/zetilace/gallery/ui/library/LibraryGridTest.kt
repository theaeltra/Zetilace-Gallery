package com.zetilace.gallery.ui.library

import com.zetilace.gallery.core.MediaItems
import com.zetilace.gallery.core.Sections
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/** A grid without rows. [media] holds the volume and id of each item. */
internal fun testGrid(volumes: List<String>, media: List<Pair<Int, Long>>): LibraryGrid {
    val buffer = ByteBuffer.allocate(media.size * MediaItems.LENGTH).order(ByteOrder.LITTLE_ENDIAN)
    media.forEachIndexed { at, (volume, id) ->
        buffer.putLong(at * MediaItems.LENGTH, id)
        buffer.putShort(at * MediaItems.LENGTH + 28, volume.toShort())
    }
    return LibraryGrid(MediaItems(buffer, media.size), Sections(LongArray(0)), volumes, emptyList(), emptyList())
}

class LibraryGridTest {
    @Test
    fun `an item is found by volume name and id`() {
        val old = testGrid(listOf("card", "main"), listOf(0 to 7L, 1 to 7L, 1 to 8L))
        val new = testGrid(listOf("main"), listOf(0 to 9L, 0 to 7L, 0 to 8L))
        assertEquals(1, new.find(old, 1))
        assertEquals(2, new.find(old, 2))
    }

    @Test
    fun `the next remaining item replaces a missing one`() {
        val old = testGrid(listOf("a"), listOf(0 to 1L, 0 to 2L, 0 to 3L, 0 to 4L))
        val new = testGrid(listOf("a"), listOf(0 to 4L, 0 to 3L, 0 to 1L))
        assertEquals(1, new.find(old, 1))
        assertEquals(-1, testGrid(listOf("a"), listOf(0 to 1L)).find(old, 1))
    }

    @Test
    fun `wider screens get more columns`() {
        assertEquals(listOf(3, 4, 5, 7), columnOptions(320f))
        assertEquals(listOf(3, 4, 5, 7), columnOptions(411f))
        assertEquals(listOf(6, 8, 10, 14), columnOptions(800f))
    }

    @Test
    fun `durations are short`() {
        assertEquals("0:00", formatDuration(999))
        assertEquals("0:07", formatDuration(7_400))
        assertEquals("12:30", formatDuration(750_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }
}
