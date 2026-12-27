package com.zetilace.gallery.ui.library

import com.zetilace.gallery.core.Sections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridGeometryTest {
    private fun header(section: Int) = (1L shl 62) or section.toLong()
    private fun range(start: Int, count: Int) = (count.toLong() shl 32) or start.toLong()

    /** Two days with 4 and 2 items in 3 columns. */
    private val dated = GridGeometry(
        rows = longArrayOf(header(0), range(0, 3), range(3, 1), header(1), range(4, 2)),
        sections = Sections(longArrayOf(20, range(0, 4), 10, range(4, 2))),
        headerPx = 50,
        rowPx = 100,
    )

    @Test
    fun `positions include headers`() {
        assertEquals(listOf(0, 50, 150, 250, 300, 400), (0..dated.size).map(dated::top))
        assertEquals(400, dated.height)
        assertEquals(listOf(0, 0, 0, 1, 1), (0 until dated.size).map(dated::sectionAt))
    }

    @Test
    fun `every pixel belongs to the row drawn there`() {
        for (y in 0 until dated.height) {
            val row = dated.rowAt(y)
            assertTrue(y in dated.top(row) until dated.top(row + 1))
        }
        assertEquals(0, dated.rowAt(-10))
        assertEquals(4, dated.rowAt(9_999))
    }

    @Test
    fun `items are found in photo rows and not in headers`() {
        assertEquals(listOf(1, 1, 1, 2, 4, 4), (0..5).map(dated::rowOf))
        assertEquals(listOf(0, 0, 3, 4, 4), (0 until dated.size).map(dated::firstItem))
    }

    @Test
    fun `an order without dates has no headers`() {
        val plain = GridGeometry(
            rows = longArrayOf(range(0, 3), range(3, 3)),
            sections = Sections(longArrayOf(Long.MIN_VALUE, range(0, 6))),
            headerPx = 50,
            rowPx = 100,
        )
        assertEquals(listOf(0, 100, 200), (0..2).map(plain::top))
        assertEquals(1, plain.rowOf(5))
    }

    @Test
    fun `nothing has no height`() {
        assertEquals(0, GridGeometry(LongArray(0), Sections(LongArray(0)), 50, 100).height)
    }
}
