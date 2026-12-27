package com.zetilace.gallery.ui.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionTest {
    private val selection = SelectionState()

    private fun selected() = selection.items.toIntArray().toList()

    @Test
    fun `a day is selected completely before it is deselected`() {
        selection.toggle(3)
        selection.toggle(2..5)
        assertEquals(listOf(2, 3, 4, 5), selected())
        selection.toggle(2..5)
        assertEquals(0, selection.count)
        assertTrue(selection.isActive)
    }

    @Test
    fun `dragging back restores what was selected before`() {
        selection.toggle(6)
        selection.beginDrag(4)
        selection.dragTo(8)
        assertEquals(listOf(4, 5, 6, 7, 8), selected())
        selection.dragTo(3)
        assertEquals(listOf(3, 4, 6), selected())
        selection.endDrag()
        selection.dragTo(9)
        assertEquals(listOf(3, 4, 6), selected())
    }

    @Test
    fun `dragging from a selected item deselects`() {
        selection.toggle(0..5)
        selection.beginDrag(2)
        selection.dragTo(4)
        assertEquals(listOf(0, 1, 5), selected())
    }

    @Test
    fun `the same media stays selected in a new grid`() {
        selection.show(testGrid(listOf("card", "main"), listOf(0 to 7L, 1 to 7L, 1 to 8L, 1 to 9L)))
        selection.toggle(1..2)
        selection.show(testGrid(listOf("main", "card"), listOf(0 to 10L, 0 to 9L, 1 to 7L, 0 to 7L)))
        assertEquals(listOf(3), selected())
        assertEquals(setOf("main"), selection.media().keys)
        assertArrayEquals(longArrayOf(7), selection.media()["main"])
    }

    @Test
    fun `selected media is grouped by volume in order of its ids`() {
        selection.show(testGrid(listOf("card", "main"), listOf(1 to 9L, 0 to 5L, 1 to 3L)))
        selection.toggle(0..2)
        val media = selection.media()
        assertArrayEquals(longArrayOf(5), media["card"])
        assertArrayEquals(longArrayOf(3, 9), media["main"])
    }

    @Test
    fun `clearing ends the selection`() {
        selection.beginDrag(1)
        selection.clear()
        assertFalse(selection.isActive || selection.isDragging)
        assertEquals(0, selection.count)
    }

    @Test
    fun `the list scrolls faster closer to the edge`() {
        assertEquals(0f, edgeSpeed(500f, 0f, 1000f, 100f), 0f)
        assertEquals(-0.5f, edgeSpeed(50f, 0f, 1000f, 100f), 0.001f)
        assertEquals(0.5f, edgeSpeed(950f, 0f, 1000f, 100f), 0.001f)
        assertEquals(-1f, edgeSpeed(-300f, 0f, 1000f, 100f), 0f)
        assertEquals(1f, edgeSpeed(1300f, 0f, 1000f, 100f), 0f)
    }
}
