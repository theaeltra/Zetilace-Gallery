package com.zetilace.gallery.ui.edit

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.zetilace.gallery.R
import com.zetilace.gallery.data.CropArea
import kotlin.math.max
import kotlin.math.min

/** [ratio] is the longer side by the shorter one. */
enum class CropShape(@param:StringRes val label: Int, private val ratio: Float?) {
    Free(R.string.edit_free, null),
    Original(R.string.edit_original, null),
    Square(R.string.edit_square, 1f),
    FourToThree(R.string.edit_four_to_three, 4f / 3),
    Wide(R.string.edit_wide, 16f / 9),
    ;

    /** Width by height of a [CropArea] on a photo with [width] and [height]. Null if anything goes. */
    fun ratioOn(width: Int, height: Int): Float? = when {
        this == Original -> 1f
        ratio == null -> null
        width >= height -> ratio * height / width
        else -> height / (ratio * width)
    }
}

/** The largest area in the middle with this [ratio]. */
internal fun largestArea(ratio: Float): CropArea {
    val width = min(1f, ratio)
    val height = min(1f, 1 / ratio)
    return CropArea((1 - width) / 2, (1 - height) / 2, (1 + width) / 2, (1 + height) / 2)
}

/** -1 is the left or the top edge, 1 the right or the bottom one. Neither of them moves the whole area. */
internal data class CropHandle(val x: Int, val y: Int)

/** [moveX] and [moveY] count from where the drag started, when this was the area. */
internal fun CropArea.dragged(
    handle: CropHandle,
    moveX: Float,
    moveY: Float,
    ratio: Float?,
    minWidth: Float,
    minHeight: Float,
): CropArea {
    if (handle.x == 0 && handle.y == 0) {
        val newLeft = (left + moveX).coerceIn(0f, max(0f, 1 - width))
        val newTop = (top + moveY).coerceIn(0f, max(0f, 1 - height))
        return CropArea(newLeft, newTop, min(1f, newLeft + width), min(1f, newTop + height))
    }
    if (ratio == null) {
        return CropArea(
            left = if (handle.x < 0) (left + moveX).coerceIn(0f, max(0f, right - minWidth)) else left,
            top = if (handle.y < 0) (top + moveY).coerceIn(0f, max(0f, bottom - minHeight)) else top,
            right = if (handle.x > 0) (right + moveX).coerceIn(min(1f, left + minWidth), 1f) else right,
            bottom = if (handle.y > 0) (bottom + moveY).coerceIn(min(1f, top + minHeight), 1f) else bottom,
        )
    }
    val byWidth = width + handle.x * moveX
    val byHeight = (height + handle.y * moveY) * ratio
    val wanted = if (handle.y == 0) byWidth else if (handle.x == 0) byHeight else max(byWidth, byHeight)
    val newWidth = wanted
        .coerceAtLeast(max(minWidth, minHeight * ratio))
        .coerceAtMost(min(room(left, right, handle.x), room(top, bottom, handle.y) * ratio))
    val (newLeft, newRight) = resized(left, right, handle.x, newWidth)
    val (newTop, newBottom) = resized(top, bottom, handle.y, newWidth / ratio)
    return CropArea(newLeft, newTop, newRight, newBottom)
}

/** The length that fits if the edge at [side] moves, or both if that is 0. */
private fun room(start: Float, end: Float, side: Int): Float = when {
    side < 0 -> end
    side > 0 -> 1 - start
    else -> min(start + end, 2 - start - end)
}

private fun resized(start: Float, end: Float, side: Int, length: Float): Pair<Float, Float> = when {
    side < 0 -> max(0f, end - length) to end
    side > 0 -> start to min(1f, start + length)
    else -> max(0f, (start + end - length) / 2) to min(1f, (start + end + length) / 2)
}

/** Where a photo with [width] and [height] is shown. */
internal fun frameOf(width: Int, height: Int, room: Size, margin: Float): Rect {
    val scale = min(max(1f, room.width - 2 * margin) / width, max(1f, room.height - 2 * margin) / height)
    val size = Size(width * scale, height * scale)
    return Rect(Offset((room.width - size.width) / 2, (room.height - size.height) / 2), size)
}

internal fun CropArea.on(frame: Rect) = Rect(
    left = frame.left + left * frame.width,
    top = frame.top + top * frame.height,
    right = frame.left + right * frame.width,
    bottom = frame.top + bottom * frame.height,
)

/** Null if [position] is further than [reach] away from [box]. */
internal fun handleAt(position: Offset, box: Rect, reach: Float): CropHandle? {
    if (!box.inflate(reach).contains(position)) return null
    // Leaves room in the middle of a small area to move it.
    fun side(at: Float, start: Float, end: Float): Int {
        val inside = min(reach, (end - start) / 3)
        return if (at < start + inside) -1 else if (at > end - inside) 1 else 0
    }
    return CropHandle(side(position.x, box.left, box.right), side(position.y, box.top, box.bottom))
}
