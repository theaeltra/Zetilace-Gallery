package com.zetilace.gallery.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.max
import kotlin.math.min

/**
 * How a photo is placed in the viewport. At scale 1 the whole photo fits.
 *
 * [offset] is the distance between the centers of the photo and the viewport.
 */
data class Zoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    val isZoomed: Boolean get() = scale > 1.01f
}

/** Limits for a photo of [image] pixels in a [viewport]. */
data class ZoomArea(val image: Size, val viewport: Size) {
    /** Size of the photo at scale 1. */
    val fitted: Size = run {
        val scale = min(viewport.width / image.width, viewport.height / image.height)
        Size(image.width * scale, image.height * scale)
    }

    /** Fills the viewport, or at least enlarges the photo noticeably. */
    val doubleTapScale: Float =
        max(MIN_DOUBLE_TAP, max(viewport.width / fitted.width, viewport.height / fitted.height))

    /** Enough to see single pixels. */
    val maxScale: Float = max(2f * image.width / fitted.width, 2f * doubleTapScale)

    /** Zooms by [factor] so that the point below [center] stays there, then moves by [pan]. */
    fun transform(zoom: Zoom, center: Offset, factor: Float, pan: Offset): Zoom {
        val scale = (zoom.scale * factor).coerceIn(1f, maxScale)
        val fromMiddle = center - Offset(viewport.width / 2, viewport.height / 2)
        val offset = fromMiddle - (fromMiddle - zoom.offset) * (scale / zoom.scale) + pan
        return Zoom(scale, limit(scale, offset))
    }

    fun doubleTap(zoom: Zoom, at: Offset): Zoom =
        if (zoom.isZoomed) Zoom() else transform(Zoom(), at, doubleTapScale, Offset.Zero)

    /** Keeps the photo at the edges of the viewport, or centered if it is smaller. */
    fun limit(scale: Float, offset: Offset): Offset {
        val x = max(0f, (fitted.width * scale - viewport.width) / 2)
        val y = max(0f, (fitted.height * scale - viewport.height) / 2)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    /** The visible part of the photo in pixels, empty if there is none. */
    fun visible(zoom: Zoom): Rect {
        val perPixel = fitted.width * zoom.scale / image.width
        val left = image.width / 2 - (viewport.width / 2 + zoom.offset.x) / perPixel
        val top = image.height / 2 - (viewport.height / 2 + zoom.offset.y) / perPixel
        return Rect(left, top, left + viewport.width / perPixel, top + viewport.height / perPixel)
            .intersect(Rect(Offset.Zero, image))
    }

    /** Photo pixels per screen pixel. */
    fun density(zoom: Zoom): Float = image.width / (fitted.width * zoom.scale)

    private companion object {
        const val MIN_DOUBLE_TAP = 2.5f
    }
}
