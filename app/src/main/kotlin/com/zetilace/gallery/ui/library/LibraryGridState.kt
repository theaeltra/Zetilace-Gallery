package com.zetilace.gallery.ui.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Scroll position and zoom of the grid. Keeps the same photos in view when either changes. */
@Stable
class LibraryGridState internal constructor(
    val list: LazyListState = LazyListState(),
    level: Int = 0,
    private var anchor: Anchor? = null,
) {
    /** Index into the column options. */
    var level by mutableIntStateOf(level)
        private set

    /** The fast scroller passes photos too quickly to load them. */
    var isSkimming by mutableStateOf(false)
        internal set

    var scale by mutableFloatStateOf(1f)
        internal set
    var origin by mutableStateOf(TransformOrigin.Center)
        private set

    /** Of the grid within the window. */
    internal var position = Offset.Zero
    internal var gapPx = 0

    private var shown: Shown? = null
    private var pinched: Pinched? = null

    /** Where the list was put to show [anchor]. */
    private var anchoredIndex = -1
    private var anchoredOffset = 0

    fun nextLevel(grid: LibraryGrid) {
        pinched = null
        level = (level + 1) % grid.columnOptions.size
    }

    /** To be called when a composition is applied, before the list is measured. */
    internal fun show(grid: LibraryGrid, level: Int, geometry: GridGeometry) {
        val old = shown
        if (old != null && old.isSame(grid, level, geometry)) return
        val pinched = pinched
        if (pinched != null && old?.grid === grid) {
            shown = Shown(grid, level, geometry)
            val above = pinched.y - (pinched.fraction * geometry.rowPx).roundToInt()
            scrollTo(geometry.rowOf(pinched.item), -above)
            return
        }
        this.pinched = null
        val index = list.firstVisibleItemIndex
        val anchor = anchor()
        shown = Shown(grid, level, geometry)
        // New photos appear at the top, so someone who is there wants to see them.
        if (index == 0 || anchor == null) return

        val item = grid.indexOf(anchor.volume, anchor.id).takeIf { it >= 0 }
            ?: old?.let { grid.find(it.grid, it.grid.indexOf(anchor.volume, anchor.id)) }
            ?: -1
        if (item < 0) return scrollTo(minOf(index - 1, geometry.size), 0)

        var row = geometry.rowOf(item)
        var offset = (anchor.fraction * geometry.rowPx).roundToInt()
        if (anchor.isHeader) {
            val hasHeader = row > 0 && geometry.isHeader(row - 1) && geometry.firstItem(row - 1) == item
            if (hasHeader) row--
            offset = if (hasHeader) (anchor.fraction * geometry.headerPx).roundToInt() else 0
        }
        scrollTo(row, offset)
        this.anchor = anchor
        anchoredIndex = list.firstVisibleItemIndex
        anchoredOffset = list.firstVisibleItemScrollOffset
    }

    /**
     * The photo at the top. Stays the same until the list is scrolled, so that turning the screen
     * back and forth ends at the same place. Null at the title.
     */
    internal fun anchor(): Anchor? {
        val shown = shown ?: return anchor
        val index = list.firstVisibleItemIndex
        val offset = list.firstVisibleItemScrollOffset
        if (index == anchoredIndex && offset == anchoredOffset) return anchor
        val geometry = shown.geometry
        if (index == 0 || geometry.size == 0) return null
        val row = minOf(index - 1, geometry.size - 1)
        val item = geometry.firstItem(row)
        val isHeader = geometry.isHeader(row)
        val height = if (isHeader) geometry.headerPx else geometry.rowPx
        return Anchor(
            volume = shown.grid.volumes[shown.grid.items.volume(item)],
            id = shown.grid.items.id(item),
            isHeader = isHeader,
            fraction = if (row < index - 1) 0f else offset.toFloat() / height,
        )
    }

    /** The title comes before the first row. */
    internal fun scrollTo(row: Int, offset: Int) = list.requestScrollToItem(row + 1, offset)

    /** Where a photo is within the window. Null if it is out of view. */
    internal fun boundsOf(volume: String, id: Long, isRtl: Boolean): Rect? {
        val shown = shown ?: return null
        val item = shown.grid.indexOf(volume, id)
        if (item < 0) return null
        val row = shown.geometry.rowOf(item)
        val layout = list.layoutInfo
        val info = layout.visibleItemsInfo.firstOrNull { it.index == row + 1 } ?: return null
        val rowPx = shown.geometry.rowPx
        val top = info.offset - layout.viewportStartOffset
        if (top + rowPx <= 0 || top >= layout.viewportSize.height) return null

        val columns = shown.grid.columnOptions[shown.level]
        val column = item - shown.geometry.firstItem(row)
        val width = layout.viewportSize.width
        val start = column * (width + gapPx) / columns
        val end = (column + 1) * (width + gapPx) / columns - gapPx
        return Rect(
            left = (if (isRtl) width - end else start).toFloat(),
            top = top.toFloat(),
            right = (if (isRtl) width - start else end).toFloat(),
            bottom = (top + rowPx - gapPx).toFloat(),
        ).translate(position)
    }

    /** Scrolls to a photo unless it is completely in view, less [topPx] at the top. */
    internal fun reveal(volume: String, id: Long, topPx: Int) {
        val shown = shown ?: return
        val item = shown.grid.indexOf(volume, id)
        if (item < 0) return
        val row = shown.geometry.rowOf(item)
        val layout = list.layoutInfo
        val end = layout.viewportEndOffset - layout.afterContentPadding
        val info = layout.visibleItemsInfo.firstOrNull { it.index == row + 1 }
        if (info != null && info.offset >= topPx && info.offset + info.size <= end) return
        scrollTo(row, -(end - shown.geometry.rowPx).coerceAtLeast(0) / 2)
    }

    /** The photo at a position within the list. Without one, the closest if not [isExact], else null. */
    internal fun itemAt(position: Offset, isRtl: Boolean, isExact: Boolean): Int? {
        val shown = shown?.takeIf { it.geometry.size > 0 } ?: return null
        val layout = list.layoutInfo
        val y = position.y.roundToInt() + layout.viewportStartOffset
        val row = (layout.visibleItemsInfo.lastOrNull { it.offset <= y }?.index ?: 0) - 1
        val isPhotos = row in 0 until shown.geometry.size && !shown.geometry.isHeader(row)
        if (!isPhotos) {
            return when {
                isExact -> null
                row < 0 -> 0
                row >= shown.geometry.size -> shown.grid.items.size - 1
                else -> shown.geometry.firstItem(row)
            }
        }
        val columns = shown.grid.columnOptions[shown.level]
        val width = layout.viewportSize.width
        val x = if (isRtl) width - position.x else position.x
        val item = shown.geometry.firstItem(row) + (x * columns / width).toInt().coerceIn(0, columns - 1)
        val last = shown.lastItem(row)
        return if (item <= last) item else last.takeIf { !isExact }
    }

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
            Pinched(
                item = if (isHeader) first else (first + column).coerceAtMost(shown.lastItem(row)),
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

    private class Shown(val grid: LibraryGrid, val level: Int, val geometry: GridGeometry) {
        fun isSame(grid: LibraryGrid, level: Int, geometry: GridGeometry) = this.grid === grid &&
            this.level == level &&
            this.geometry.rowPx == geometry.rowPx &&
            this.geometry.headerPx == geometry.headerPx

        fun lastItem(row: Int): Int =
            if (row + 1 < geometry.size) geometry.firstItem(row + 1) - 1 else grid.items.size - 1
    }

    /** A row, identified by its first item. [fraction] of its height is scrolled out of view. */
    internal class Anchor(val volume: String, val id: Long, val isHeader: Boolean, val fraction: Float)

    /** The item below the fingers, which stays at [y] while the columns change. */
    private class Pinched(val item: Int, val y: Int, val fraction: Float)
}

/** Row numbers depend on the width of the screen, so the photo at the top is saved too. */
private val GridStateSaver = listSaver<LibraryGridState, Any>(
    save = { state ->
        buildList {
            add(state.list.firstVisibleItemIndex)
            add(state.list.firstVisibleItemScrollOffset)
            add(state.level)
            state.anchor()?.let {
                add(it.volume)
                add(it.id)
                add(it.isHeader)
                add(it.fraction)
            }
        }
    },
    restore = { saved ->
        LibraryGridState(
            list = LazyListState(saved[0] as Int, saved[1] as Int),
            level = saved[2] as Int,
            anchor = if (saved.size > 3) {
                LibraryGridState.Anchor(
                    volume = saved[3] as String,
                    id = saved[4] as Long,
                    isHeader = saved[5] as Boolean,
                    fraction = saved[6] as Float,
                )
            } else {
                null
            },
        )
    },
)

@Composable
fun rememberLibraryGridState(): LibraryGridState = rememberSaveable(saver = GridStateSaver) { LibraryGridState() }
