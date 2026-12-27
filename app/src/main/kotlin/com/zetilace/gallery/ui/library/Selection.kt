package com.zetilace.gallery.ui.library

import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.mediaUri
import java.util.BitSet

/** Positions in a grid. Small enough to be copied for every change. */
@Immutable
internal class ItemSet private constructor(private val bits: BitSet) {
    val count: Int = bits.cardinality()

    operator fun contains(item: Int): Boolean = bits.get(item)

    fun containsAll(range: IntRange): Boolean = range.isEmpty() || bits.nextClearBit(range.first) > range.last

    fun with(range: IntRange, isSelected: Boolean): ItemSet {
        val changed = bits.clone() as BitSet
        changed.set(range.first, range.last + 1, isSelected)
        return ItemSet(changed)
    }

    fun toIntArray(): IntArray = bits.stream().toArray()

    companion object {
        val Empty = ItemSet(BitSet())

        fun of(items: Iterable<Int>) = ItemSet(BitSet().apply { items.forEach(::set) })
    }
}

/** What is selected in the grid that was passed to [show] last. */
@Stable
class SelectionState {
    /** Can be true without anything being selected. */
    var isActive by mutableStateOf(false)
        private set
    internal var items by mutableStateOf(ItemSet.Empty)
        private set
    private var drag by mutableStateOf<Drag?>(null)
    private var grid by mutableStateOf<LibraryGrid?>(null)

    val count: Int get() = items.count
    val isDragging: Boolean get() = drag != null

    fun begin() {
        isActive = true
    }

    fun clear() {
        isActive = false
        items = ItemSet.Empty
        drag = null
    }

    fun toggle(item: Int) = toggle(item..item)

    /** Selects all of [range], or none of it if all of it was selected. */
    fun toggle(range: IntRange) {
        isActive = true
        items = items.with(range, isSelected = !items.containsAll(range))
    }

    /** Everything between [item] and the position of the finger changes as [item] does. */
    internal fun beginDrag(item: Int) {
        drag = Drag(item, isSelecting = item !in items, base = items)
        isActive = true
        dragTo(item)
    }

    internal fun dragTo(item: Int) {
        val drag = drag ?: return
        items = drag.base.with(minOf(drag.start, item)..maxOf(drag.start, item), drag.isSelecting)
    }

    internal fun endDrag() {
        drag = null
    }

    /** Keeps the same media selected, wherever it is in [grid]. */
    internal fun show(grid: LibraryGrid) {
        val old = this.grid
        this.grid = grid
        if (old == null || old === grid || items.count == 0) return
        val selected = idsIn(old)
        val byVolume = grid.volumes.map { selected[it] }
        items = ItemSet.of(
            (0 until grid.items.size).filter { item ->
                val ids = byVolume[grid.items.volume(item)]
                ids != null && ids.binarySearch(grid.items.id(item)) >= 0
            },
        )
        drag = null
    }

    /** Ids of the selected media by volume. */
    fun media(): Map<String, LongArray> = grid?.let(::idsIn).orEmpty()

    /** True if there is nothing but favorites. */
    fun areFavorites(): Boolean {
        val shown = grid?.items ?: return false
        return items.count > 0 && items.toIntArray().all(shown::isFavorite)
    }

    fun uris(): List<Pair<Uri, MediaKind>> {
        val grid = grid ?: return emptyList()
        return items.toIntArray().map { item ->
            val kind = grid.items.kind(item)
            mediaUri(grid.volumes[grid.items.volume(item)], grid.items.id(item), kind) to kind
        }
    }

    private fun idsIn(grid: LibraryGrid): Map<String, LongArray> =
        items.toIntArray().groupBy { grid.items.volume(it) }.entries.associate { (volume, items) ->
            grid.volumes[volume] to LongArray(items.size) { grid.items.id(items[it]) }.apply { sort() }
        }

    private class Drag(val start: Int, val isSelecting: Boolean, val base: ItemSet)
}

/**
 * Takes over from the list and the photos once a finger rests. [onStart] returns whether there is something to select.
 * [onMove] is not called before the finger moves noticeably.
 */
internal suspend fun PointerInputScope.detectLongPressDrag(
    canStart: () -> Boolean,
    onStart: (Offset) -> Boolean,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    if (!canStart()) return@awaitEachGesture
    val slop = viewConfiguration.touchSlop
    fun hasMoved(to: Offset) = (to - down.position).getDistance() > slop

    val isInterrupted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        do {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()
        } while (change != null && change.pressed && !hasMoved(change.position))
        true
    } ?: false
    if (isInterrupted || !onStart(down.position)) return@awaitEachGesture

    try {
        var isMoving = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.find { it.id == down.id }
            event.changes.forEach { it.consume() }
            if (change != null) {
                isMoving = isMoving || hasMoved(change.position)
                if (isMoving) onMove(change.position)
            }
        } while (change != null && change.pressed)
    } finally {
        onEnd()
    }
}

/** How fast to scroll while a finger is near the top or bottom, from -1 to 1. */
internal fun edgeSpeed(y: Float, top: Float, bottom: Float, edge: Float): Float = when {
    y < top + edge -> -((top + edge - y) / edge).coerceAtMost(1f)
    y > bottom - edge -> ((y - bottom + edge) / edge).coerceAtMost(1f)
    else -> 0f
}
