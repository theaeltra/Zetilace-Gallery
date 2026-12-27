package com.zetilace.gallery.ui.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope

private enum class Drag { Undecided, Photo, Close, Info, Pager }

/**
 * Pinch, move, drag down to close and drag up for info. Horizontal drags that the photo has no use
 * for are left to the pager, which is a parent and therefore sees events later.
 */
internal suspend fun PointerInputScope.detectPageGestures(
    page: PageState,
    scope: CoroutineScope,
    onPull: (Offset) -> Unit,
    /** Whether the drag was long or fast enough to close the viewer. */
    onPullEnd: (isClosing: Boolean) -> Unit,
    onInfo: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    page.stop()
    // A pager that is still moving takes the touch for itself.
    var drag = if (down.isConsumed) Drag.Pager else Drag.Undecided
    var total = Offset.Zero
    val tracker = VelocityTracker()
    try {
        do {
            val event = awaitPointerEvent()
            val fingers = event.changes.count { it.pressed }
            val pan = event.calculatePan()
            if (drag == Drag.Undecided) {
                total += pan
                drag = when {
                    event.changes.any { it.isConsumed } -> Drag.Pager
                    fingers >= 2 -> if (page.canZoom && page.area != null) Drag.Photo else Drag.Pager
                    total.getDistance() <= viewConfiguration.touchSlop -> Drag.Undecided
                    page.zoom.isZoomed -> {
                        val isVertical = abs(total.y) > abs(total.x)
                        if (isVertical || page.canMove(Offset(total.x, 0f))) Drag.Photo else Drag.Pager
                    }
                    abs(total.x) >= abs(total.y) -> Drag.Pager
                    total.y > 0 -> Drag.Close
                    else -> Drag.Info
                }
            } else {
                total += pan
            }
            if (drag == Drag.Pager) continue

            if (fingers == 1 && event.changes.size == 1) {
                tracker.addPointerInputChange(event.changes[0])
            } else if (fingers > 0) {
                tracker.resetTracking()
            }
            if (drag == Drag.Undecided) continue
            if (drag == Drag.Photo && fingers > 0) {
                val center = event.calculateCentroid()
                if (center != Offset.Unspecified) page.transform(center, event.calculateZoom(), pan)
            }
            if (drag == Drag.Close) onPull(pan)
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })

        val velocity = tracker.calculateVelocity()
        when (drag) {
            Drag.Photo -> if (page.zoom.isZoomed) {
                page.fling(scope, Offset(velocity.x, velocity.y))
            } else {
                page.animateTo(scope, Zoom())
            }
            Drag.Close -> {
                drag = Drag.Undecided
                val isFar = total.y > size.height * 0.15f && velocity.y > -100.dp.toPx()
                onPullEnd(isFar || velocity.y > 1000.dp.toPx())
            }
            Drag.Info -> if (total.y < -60.dp.toPx()) onInfo()
            else -> Unit
        }
    } finally {
        // The gesture was interrupted, for example by a new page.
        if (drag == Drag.Close) onPullEnd(false)
    }
}
