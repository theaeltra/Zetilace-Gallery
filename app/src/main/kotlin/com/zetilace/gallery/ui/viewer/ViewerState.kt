package com.zetilace.gallery.ui.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Pager, controls, and the way between a thumbnail and the full screen. */
@Stable
class ViewerState(val pager: PagerState, isOpen: Boolean) {
    /** 0 is the thumbnail, 1 the full screen. */
    private val openness = Animatable(if (isOpen) 1f else 0f)

    /** The thumbnail within the window. Without one, the viewer fades. */
    private var cell by mutableStateOf<Rect?>(null)

    /** How far the photo was dragged to close the viewer. */
    var pull by mutableStateOf(Offset.Zero)
        private set
    private var pullBack: Job? = null

    var showsControls by mutableStateOf(true)
    var showsInfo by mutableStateOf(false)
    var isClosing by mutableStateOf(false)
        private set

    /** Whether the user drags through the thumbnails at the bottom. */
    var isSkimming by mutableStateOf(false)
        internal set

    /** Pages in composition by key. */
    val pages = mutableStateMapOf<Long, PageState>()

    /** Of the background and the controls. [height] is that of the screen. */
    fun alpha(height: Float): Float = openness.value * (1 - pulled(height))

    suspend fun open(cell: Rect?) {
        if (isClosing) return
        this.cell = cell
        openness.animateTo(1f, Motion)
    }

    suspend fun close(cell: Rect?) {
        isClosing = true
        this.cell = cell
        openness.animateTo(0f, Motion)
    }

    /** Follows the back gesture, which may still be cancelled. */
    suspend fun peek(cell: Rect?, progress: Float) {
        if (isClosing) return
        this.cell = cell
        openness.snapTo(1 - PEEK * progress)
    }

    fun pullBy(change: Offset) {
        pullBack?.cancel()
        pull += change
    }

    /** Lets the photo return to its place, unless it is pulled again. */
    fun endPull(scope: CoroutineScope) {
        val start = pull
        pullBack?.cancel()
        pullBack = scope.launch { Animatable(1f).animateTo(0f, Motion) { pull = start * value } }
    }

    /** Places the pager. [fitted] is the size of the current photo at scale 1. */
    fun place(layer: GraphicsLayerScope, fitted: Size?) = with(layer) {
        val open = openness.value
        val openScale = 1 - SHRINK * pulled(size.height)
        val cell = cell
        if (cell == null || fitted == null) {
            alpha = open.coerceIn(0f, 1f)
            scaleX = openScale
            scaleY = openScale
            translationX = pull.x
            translationY = pull.y
            return@with
        }
        // Thumbnails are cropped, so the photo covers the cell and the rest is clipped.
        val closedScale = max(cell.width / fitted.width, cell.height / fitted.height)
        val scale = closedScale + (openScale - closedScale) * open
        val move = lerp(cell.center - size.center, pull, open)
        scaleX = scale
        scaleY = scale
        translationX = move.x
        translationY = move.y
        if (open < 1f) {
            clip = true
            shape = CenteredRect(lerp(cell.size / closedScale, size, open))
        }
    }

    private fun pulled(height: Float): Float =
        if (height <= 0) 0f else (max(0f, pull.y) / (height / 2)).coerceAtMost(1f)

    private class CenteredRect(private val visible: Size) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
            Outline.Rectangle(Rect(size.center - visible.center, visible))
    }

    private companion object {
        const val PEEK = 0.35f
        const val SHRINK = 0.25f
        val Motion = spring<Float>(stiffness = Spring.StiffnessMediumLow)
    }
}
