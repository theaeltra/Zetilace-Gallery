package com.zetilace.gallery.ui.library

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlin.math.sqrt

/** [level] is an index into the column options, [scale] what is left to show by scaling. */
internal data class ZoomStep(val level: Int, val scale: Float)

/** Changes the number of columns once the scale is closer to the next option. */
internal fun zoomStep(level: Int, scale: Float, columns: List<Int>): ZoomStep {
    val current = columns[level].toFloat()
    val more = columns.getOrNull(level + 1)
    val fewer = columns.getOrNull(level - 1)
    return when {
        more != null && scale < sqrt(current / more) / MARGIN -> ZoomStep(level + 1, scale * more / current)
        fewer != null && scale > sqrt(current / fewer) * MARGIN -> ZoomStep(level - 1, scale * fewer / current)
        else -> ZoomStep(
            level,
            scale.coerceIn(if (more == null) 0.9f else 0f, if (fewer == null) 1.1f else Float.MAX_VALUE),
        )
    }
}

/** Avoids flicker when the fingers rest near a threshold. */
private const val MARGIN = 1.04f

/** Watches for two fingers before the list sees them. One finger is left to the list. */
internal suspend fun PointerInputScope.detectPinch(
    onStart: (Offset) -> Unit,
    onZoom: (Float) -> Unit,
    onEnd: () -> Unit,
) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    var isPinching = false
    try {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // Someone who drags to select already uses the fingers.
            val isFree = isPinching || event.changes.none { it.isConsumed }
            if (isFree && event.changes.count { it.pressed && it.previousPressed } >= 2) {
                if (!isPinching) {
                    isPinching = true
                    onStart(event.calculateCentroid(useCurrent = true))
                }
                onZoom(event.calculateZoom())
            }
            if (isPinching) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    } finally {
        if (isPinching) onEnd()
    }
}
