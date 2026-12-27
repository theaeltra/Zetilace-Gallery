package com.zetilace.gallery.ui.library

import androidx.compose.runtime.Immutable
import com.zetilace.gallery.core.MediaItems
import com.zetilace.gallery.core.Sections
import com.zetilace.gallery.data.MediaThumb
import com.zetilace.gallery.data.ThumbSize
import kotlin.math.roundToInt

/** Everything the grid needs to show one snapshot, for each number of columns. */
@Immutable
class LibraryGrid(
    val items: MediaItems,
    val sections: Sections,
    val volumes: List<String>,
    val columnOptions: List<Int>,
    /** One array of packed `GridRow` per column option. */
    val rows: List<LongArray>,
) {
    fun thumb(index: Int, size: ThumbSize) = MediaThumb(
        volume = volumes[items.volume(index)],
        id = items.id(index),
        kind = items.kind(index),
        modifiedS = items.modifiedS(index),
        quarterTurns = items.quarterTurns(index),
        size = size,
    )

    /** Position of an item, or -1. */
    fun indexOf(volume: String, id: Long): Int {
        val number = volumes.indexOf(volume)
        for (index in 0 until items.size) {
            if (items.id(index) == id && items.volume(index) == number) return index
        }
        return -1
    }

    /**
     * Position of an item of [other] in this grid. If it is gone, the next item of [other] that
     * still exists is used. Returns -1 if there is none nearby.
     */
    fun find(other: LibraryGrid, at: Int): Int {
        if (at < 0) return -1
        val same = indexOf(other.volumes[other.items.volume(at)], other.items.id(at))
        if (same >= 0) return same

        val first = at + 1
        var nearest = minOf(first + NEARBY, other.items.size)
        val ids = LongArray(nearest - first) { other.items.id(first + it) }.apply { sort() }
        var found = -1
        for (index in 0 until items.size) {
            val id = items.id(index)
            if (ids.binarySearch(id) < 0) continue
            val volume = volumes[items.volume(index)]
            val place = (first until nearest).firstOrNull {
                other.items.id(it) == id && other.volumes[other.items.volume(it)] == volume
            } ?: continue
            nearest = place
            found = index
        }
        return found
    }

    private companion object {
        const val NEARBY = 200
    }
}

/** Column choices from large to small photos. Wider screens get more columns. */
internal fun columnOptions(widthDp: Float): List<Int> {
    val scale = (widthDp / 400f).coerceAtLeast(1f)
    return listOf(3, 4, 5, 7).map { (it * scale).roundToInt() }
}
