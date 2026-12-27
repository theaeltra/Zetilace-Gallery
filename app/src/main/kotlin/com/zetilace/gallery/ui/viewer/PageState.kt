package com.zetilace.gallery.ui.viewer

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Zoom of one page. [image] is the size of the picture, of which only the shape matters at first. */
@Stable
class PageState(val canZoom: Boolean, image: Size?) {
    var image by mutableStateOf(image)

    var viewport by mutableStateOf(Size.Zero)
        private set
    var zoom by mutableStateOf(Zoom())
        private set

    val area: ZoomArea? by derivedStateOf {
        val size = this.image
        if (size == null || size.isEmpty() || viewport.isEmpty()) null else ZoomArea(size, viewport)
    }

    private var motion: Job? = null

    fun resize(viewport: Size) {
        if (viewport == this.viewport) return
        reset()
        this.viewport = viewport
    }

    fun stop() {
        motion?.cancel()
        motion = null
    }

    fun reset() {
        stop()
        zoom = Zoom()
    }

    fun transform(center: Offset, factor: Float, pan: Offset) {
        zoom = area?.transform(zoom, center, factor, pan) ?: return
    }

    /** Whether a zoomed photo has more to show when dragged by [pan]. */
    fun canMove(pan: Offset): Boolean {
        val moved = area?.limit(zoom.scale, zoom.offset + pan) ?: return false
        return (moved - zoom.offset).getDistanceSquared() > 0.25f
    }

    fun doubleTap(scope: CoroutineScope, at: Offset) {
        if (canZoom) area?.let { animateTo(scope, it.doubleTap(zoom, at)) }
    }

    /** The same as a double tap, for those who cannot do one. */
    fun toggleZoom(scope: CoroutineScope) = doubleTap(scope, viewport.center)

    fun animateTo(scope: CoroutineScope, target: Zoom) {
        stop()
        val start = zoom
        if (start == target) return
        motion = scope.launch {
            animate(0f, 1f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                zoom = Zoom(
                    scale = start.scale + (target.scale - start.scale) * value,
                    offset = lerp(start.offset, target.offset, value),
                )
            }
        }
    }

    fun fling(scope: CoroutineScope, velocity: Offset) {
        stop()
        val start = zoom.offset
        motion = scope.launch {
            AnimationState(Offset.VectorConverter, Offset.Zero, velocity).animateDecay(exponentialDecay()) {
                val target = start + value
                val offset = area?.limit(zoom.scale, target) ?: target
                zoom = zoom.copy(offset = offset)
                // Both edges reached, so nothing moves any more.
                if (offset.x != target.x && offset.y != target.y) cancelAnimation()
            }
        }
    }
}
