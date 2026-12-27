package com.zetilace.gallery.ui.library

import com.zetilace.gallery.core.GridRow
import com.zetilace.gallery.core.Sections

/** Pixel positions of all rows, without laying them out. */
class GridGeometry(
    private val rows: LongArray,
    private val sections: Sections,
    val headerPx: Int,
    val rowPx: Int,
) {
    val size: Int get() = rows.size
    val height: Int get() = top(rows.size)

    private val hasHeaders = rows.isNotEmpty() && isHeader(0)

    fun isHeader(row: Int): Boolean = GridRow(rows[row]).isHeader

    /** The first item of a row, or of the section below a header. */
    fun firstItem(row: Int): Int = with(GridRow(rows[row])) {
        if (isHeader) sections.start(section) else start
    }

    fun sectionAt(row: Int): Int = with(GridRow(rows[row])) {
        if (isHeader) section else sectionOf(start)
    }

    fun top(row: Int): Int {
        val headers = when {
            !hasHeaders -> 0
            row == rows.size -> sections.size
            isHeader(row) -> GridRow(rows[row]).section
            else -> sectionAt(row) + 1
        }
        return headers * headerPx + (row - headers) * rowPx
    }

    fun rowAt(y: Int): Int = lastWhere(rows.size) { top(it) <= y }

    /** The row that shows an item. */
    fun rowOf(item: Int): Int = lastWhere(rows.size) { firstItem(it) <= item }

    private fun sectionOf(item: Int): Int = lastWhere(sections.size) { sections.start(it) <= item }

    /** Last index that matches, given that all matches come first. Returns 0 if none does. */
    private inline fun lastWhere(size: Int, matches: (Int) -> Boolean): Int {
        var low = 0
        var high = size - 1
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (matches(middle)) low = middle else high = middle - 1
        }
        return low
    }
}
