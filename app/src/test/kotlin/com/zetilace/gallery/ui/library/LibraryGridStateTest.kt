package com.zetilace.gallery.ui.library

import androidx.compose.foundation.lazy.LazyListState
import com.zetilace.gallery.core.Sections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryGridStateTest {
    /** One day with a header, and rows of 3 or 6 photos. */
    private fun grid(ids: List<Long>): LibraryGrid {
        val options = listOf(3, 6)
        return LibraryGrid(
            items = testGrid(listOf("main"), ids.map { 0 to it }).items,
            sections = Sections(longArrayOf(1, ids.size.toLong() shl 32)),
            volumes = listOf("main"),
            columnOptions = options,
            rows = options.map { columns ->
                val photos = ids.indices.step(columns).map { start ->
                    minOf(columns, ids.size - start).toLong() shl 32 or start.toLong()
                }
                (listOf(1L shl 62) + photos).toLongArray()
            },
        )
    }

    private fun LibraryGridState.show(grid: LibraryGrid, level: Int, rowPx: Int) =
        show(grid, level, GridGeometry(grid.rows[level], grid.sections, 50, rowPx))

    private fun LibraryGridState.position() = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset

    // Item 0 of the list is the title, item 1 the header, item 2 the first row.
    @Test
    fun `turning the screen back and forth ends at the same place`() {
        val grid = grid((1L..60L).toList())
        val state = LibraryGridState(LazyListState(5, 40))
        state.show(grid, 0, 100)
        assertEquals(5 to 40, state.position())
        state.show(grid, 1, 200)
        assertEquals(3 to 80, state.position())
        state.show(grid, 0, 100)
        assertEquals(5 to 40, state.position())
    }

    @Test
    fun `a saved photo is found with other columns`() {
        val grid = grid((1L..60L).toList())
        val first = LibraryGridState(LazyListState(9, 50))
        first.show(grid, 0, 100)
        val restored = LibraryGridState(LazyListState(9, 50), 0, first.anchor())
        restored.show(grid, 1, 100)
        assertEquals(5 to 50, restored.position())
    }

    @Test
    fun `new photos do not move the view unless it is at the top`() {
        val old = grid((4L..60L).toList())
        val new = grid((1L..60L).toList())
        val state = LibraryGridState(LazyListState(5, 10))
        state.show(old, 0, 100)
        state.show(new, 0, 100)
        assertEquals(6 to 10, state.position())

        val top = LibraryGridState()
        top.show(old, 0, 100)
        top.show(new, 0, 100)
        assertEquals(0 to 0, top.position())
        assertNull(top.anchor())
    }

    @Test
    fun `the next photo takes over when the one at the top is gone`() {
        val state = LibraryGridState(LazyListState(4, 0))
        state.show(grid((1L..60L).toList()), 0, 100)
        state.show(grid((1L..6L).toList() + (10L..60L).toList()), 0, 100)
        assertEquals(4 to 0, state.position())
    }
}
