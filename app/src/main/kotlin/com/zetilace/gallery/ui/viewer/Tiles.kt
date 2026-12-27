package com.zetilace.gallery.ui.viewer

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/** A square part of a photo, decoded at 1/[sample] of its size. */
data class Tile(val sample: Int, val column: Int, val row: Int) {
    /** The part of the upright photo that this tile covers. */
    fun area(image: IntSize): IntRect {
        val side = SIDE * sample
        return IntRect(
            left = column * side,
            top = row * side,
            right = minOf((column + 1) * side, image.width),
            bottom = minOf((row + 1) * side, image.height),
        )
    }

    companion object {
        const val SIDE = 512
    }
}

/** The largest power of two that still gives one decoded pixel per screen pixel. */
fun sampleFor(density: Float): Int {
    var sample = 1
    while (sample * 2 <= density) sample *= 2
    return sample
}

/** Tiles needed to cover the [visible] part of the photo. */
fun tilesFor(visible: Rect, image: IntSize, sample: Int): List<Tile> {
    if (visible.isEmpty) return emptyList()
    val side = Tile.SIDE * sample
    val columns = (visible.left.toInt() / side)..(lastPixel(visible.right, image.width) / side)
    val rows = (visible.top.toInt() / side)..(lastPixel(visible.bottom, image.height) / side)
    return rows.flatMap { row -> columns.map { column -> Tile(sample, column, row) } }
}

private fun lastPixel(end: Float, size: Int): Int = (end.toInt()).coerceIn(0, size - 1)

/**
 * Where [area] of the upright photo is stored in the file, which has to be turned clockwise by
 * [quarterTurns] to be upright. [image] is the size of the upright photo.
 */
fun storedArea(area: IntRect, image: IntSize, quarterTurns: Int): IntRect = when (quarterTurns) {
    1 -> IntRect(area.top, image.width - area.right, area.bottom, image.width - area.left)
    2 -> IntRect(
        image.width - area.right,
        image.height - area.bottom,
        image.width - area.left,
        image.height - area.top,
    )
    3 -> IntRect(image.height - area.bottom, area.left, image.height - area.top, area.right)
    else -> area
}
