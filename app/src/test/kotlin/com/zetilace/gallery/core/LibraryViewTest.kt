package com.zetilace.gallery.core

import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryViewTest {
    /** The same bytes are produced by a test in `wire.rs`. */
    @Test
    fun `item layout matches Rust`() {
        val bytes = "040302010000000000f153650000000000000000dc0500000000000000000107".hexToByteArray()
        val items = MediaItems(ByteBuffer.wrap(bytes), 1)
        assertEquals(0x01020304L, items.id(0))
        assertEquals(1_700_000_000L, items.modifiedS(0))
        assertEquals(0, items.snapshotIndex(0))
        assertEquals(1500, items.durationMs(0))
        assertEquals(0, items.folder(0))
        assertEquals(0, items.volume(0))
        assertEquals(MediaKind.Video, items.kind(0))
        assertEquals(3, items.quarterTurns(0))
        assertTrue(items.isFavorite(0))
    }

    @Test
    fun `rows are unpacked`() {
        val header = GridRow(1L shl 62 or 7)
        assertTrue(header.isHeader)
        assertEquals(7, header.section)
        val row = GridRow(3L shl 32 or 90_000)
        assertFalse(row.isHeader)
        assertEquals(90_000, row.start)
        assertEquals(3, row.count)
    }

    @Test
    fun `sections are unpacked`() {
        val sections = Sections(longArrayOf(19_675, 1L shl 32, Long.MIN_VALUE, 5L shl 32 or 1))
        assertEquals(2, sections.size)
        assertEquals(19_675L, sections.day(0))
        assertEquals(0, sections.start(0))
        assertEquals(1, sections.count(0))
        assertNull(sections.day(1))
        assertEquals(1, sections.start(1))
        assertEquals(5, sections.count(1))
    }

    @Test
    fun `zone offsets follow daylight saving time`() {
        assertArrayEquals(longArrayOf(Long.MIN_VALUE, 0), zoneOffsets(ZoneOffset.UTC))
        val pairs = zoneOffsets(ZoneId.of("Europe/Berlin")).toList().chunked(2)
        assertEquals(pairs.sortedBy { it[0] }, pairs)
        fun offsetAt(time: String) = pairs.last { it[0] <= Instant.parse(time).toEpochMilli() }[1]
        assertEquals(3_600_000L, offsetAt("2026-01-01T00:00:00Z"))
        assertEquals(7_200_000L, offsetAt("2026-07-01T00:00:00Z"))
    }
}
