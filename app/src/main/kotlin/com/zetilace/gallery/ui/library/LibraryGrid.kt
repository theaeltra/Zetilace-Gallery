package com.zetilace.gallery.ui.library

import androidx.compose.runtime.Immutable
import com.zetilace.gallery.core.MediaItems
import com.zetilace.gallery.core.Sections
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
    /**
     * Position of an item of [other] in this grid. If it is gone, the next item of [other] that
     * still exists is used. Returns -1 if there is none nearby.
     */
    fun find(other: LibraryGrid, at: Int): Int {
        val volume = volumes.indexOf(other.volumes[other.items.volume(at)])
        val id = other.items.id(at)
        for (index in 0 until items.size) {
            if (items.id(index) == id && items.volume(index) == volume) return index
        }
        val order = HashMap<Pair<String, Long>, Int>()
        for (index in at + 1 until minOf(at + 1 + NEARBY, other.items.size)) {
            order[other.volumes[other.items.volume(index)] to other.items.id(index)] = index
        }
        var nearest = Int.MAX_VALUE
        var found = -1
        for (index in 0 until items.size) {
            val place = order[volumes[items.volume(index)] to items.id(index)] ?: continue
            if (place < nearest) {
                nearest = place
                found = index
            }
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
