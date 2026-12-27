package com.zetilace.gallery.ui.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Scroll position and zoom of the grid. Keeps the same photos in view when either changes. */
@Stable
class LibraryGridState(val list: LazyListState, level: MutableIntState) {
    /** Index into the column options. */
    var level by level
        private set

    var scale by mutableFloatStateOf(1f)
        internal set
    var origin by mutableStateOf(TransformOrigin.Center)
        private set

    private var shown: Shown? = null
    private var pinched: Pinched? = null

    fun nextLevel(grid: LibraryGrid) {
        pinched = null
        level = (level + 1) % grid.columnOptions.size
    }

    /** To be called when a composition is applied, before the list is measured. */
    internal fun show(grid: LibraryGrid, level: Int, geometry: GridGeometry) {
        val old = shown
        shown = Shown(grid, level, geometry)
        if (old == null || (old.grid === grid && old.level == level)) return
        val pinched = pinched
        if (pinched != null && old.grid === grid) {
            val above = pinched.y - (pinched.fraction * geometry.rowPx).roundToInt()
            scrollTo(geometry.rowOf(pinched.item), -above)
        } else {
            this.pinched = null
            keepPlace(old, grid, geometry)
        }
    }

    private fun keepPlace(old: Shown, grid: LibraryGrid, geometry: GridGeometry) {
        val index = list.firstVisibleItemIndex
        // New photos appear at the top, so someone who is there wants to see them.
        if (index == 0) return
        val row = index - 1
        if (row >= old.geometry.size) return scrollTo(geometry.size, 0)

        val item = old.geometry.firstItem(row)
        val found = if (old.grid === grid) item else grid.find(old.grid, item)
        if (found < 0) return scrollTo(minOf(row, geometry.size), 0)

        val target = geometry.rowOf(found)
        val offset = list.firstVisibleItemScrollOffset
        if (!old.geometry.isHeader(row)) {
            scrollTo(target, (offset.toLong() * geometry.rowPx / old.geometry.rowPx).toInt())
        } else if (target > 0 && geometry.isHeader(target - 1) && geometry.firstItem(target - 1) == found) {
            scrollTo(target - 1, offset)
        } else {
            scrollTo(target, 0)
        }
    }

    /** The title comes before the first row. */
    internal fun scrollTo(row: Int, offset: Int) = list.requestScrollToItem(row + 1, offset)

    internal fun startPinch(center: Offset, size: IntSize) {
        val shown = shown ?: return
        origin = TransformOrigin(center.x / size.width, center.y / size.height)
        val y = center.y.roundToInt() + list.layoutInfo.viewportStartOffset
        val info = list.layoutInfo.visibleItemsInfo.lastOrNull { it.offset <= y }
        val row = (info?.index ?: 0) - 1
        pinched = if (info != null && row in 0 until shown.geometry.size) {
            val columns = shown.grid.columnOptions[shown.level]
            val column = (center.x * columns / size.width).toInt().coerceIn(0, columns - 1)
            val isHeader = shown.geometry.isHeader(row)
            val first = shown.geometry.firstItem(row)
            val last = if (row + 1 < shown.geometry.size) {
                shown.geometry.firstItem(row + 1) - 1
            } else {
                shown.grid.items.size - 1
            }
            Pinched(
                item = if (isHeader) first else (first + column).coerceAtMost(last),
                y = y,
                fraction = if (isHeader) 0f else (y - info.offset).toFloat() / info.size,
            )
        } else {
            null
        }
    }

    /** Returns whether the number of columns changed. */
    internal fun zoom(factor: Float): Boolean {
        val grid = shown?.grid ?: return false
        val step = zoomStep(level, scale * factor, grid.columnOptions)
        scale = step.scale
        val isNew = step.level != level
        level = step.level
        return isNew
    }

    private class Shown(val grid: LibraryGrid, val level: Int, val geometry: GridGeometry)

    /** The item below the fingers, which stays at [y] while the columns change. */
    private class Pinched(val item: Int, val y: Int, val fraction: Float)
}

@Composable
fun rememberLibraryGridState(): LibraryGridState {
    val list = rememberLazyListState()
    val level = rememberSaveable { mutableIntStateOf(0) }
    return remember(list, level) { LibraryGridState(list, level) }
}
