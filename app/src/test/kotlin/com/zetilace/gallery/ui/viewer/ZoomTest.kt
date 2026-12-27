package com.zetilace.gallery.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTest {
    private val area = ZoomArea(image = Size(4000f, 3000f), viewport = Size(1000f, 2000f))

    @Test
    fun `whole photo is visible at first`() {
        assertEquals(Size(1000f, 750f), area.fitted)
        val visible = area.visible(Zoom())
        assertEquals(0f, visible.left, 0.5f)
        assertEquals(0f, visible.top, 0.5f)
        assertEquals(4000f, visible.right, 0.5f)
        assertEquals(3000f, visible.bottom, 0.5f)
    }

    @Test
    fun `point below the fingers stays in place`() {
        val center = Offset(300f, 1000f)
        val before = area.transform(Zoom(), Offset(500f, 1000f), 4f, Offset.Zero)
        val after = area.transform(before, center, 1.5f, Offset.Zero)
        assertEquals(photoX(before, center.x), photoX(after, center.x), 0.5f)
    }

    private fun photoX(zoom: Zoom, x: Float): Float =
        area.visible(zoom).left + x * area.density(zoom)

    @Test
    fun `photo cannot leave the viewport`() {
        val zoom = area.transform(Zoom(), Offset(500f, 1000f), 4f, Offset(90_000f, 90_000f))
        assertEquals(0f, area.visible(zoom).left, 0.5f)
        assertEquals(0f, area.visible(zoom).top, 0.5f)
        // Still less high than the viewport, so it stays centered.
        assertEquals(0f, area.transform(Zoom(), Offset.Zero, 1.5f, Offset(0f, 500f)).offset.y, 0f)
    }

    @Test
    fun `scale has limits and double tap toggles`() {
        assertEquals(1f, area.transform(Zoom(), Offset.Zero, 0.1f, Offset.Zero).scale, 0f)
        assertEquals(area.maxScale, area.transform(Zoom(), Offset.Zero, 1e6f, Offset.Zero).scale, 0f)
        val zoomed = area.doubleTap(Zoom(), Offset(100f, 900f))
        assertTrue(zoomed.isZoomed)
        assertFalse(area.doubleTap(zoomed, Offset(100f, 900f)).isZoomed)
    }

    @Test
    fun `tiles cover exactly the visible part`() {
        val image = IntSize(4000, 3000)
        assertEquals(1, sampleFor(1.9f))
        assertEquals(4, sampleFor(4f))
        assertEquals(1, sampleFor(0.2f))

        val whole = tilesFor(area.visible(Zoom()), image, sample = 4)
        assertEquals(listOf(Tile(4, 0, 0), Tile(4, 1, 0), Tile(4, 0, 1), Tile(4, 1, 1)), whole)
        assertEquals(IntRect(2048, 2048, 4000, 3000), whole.last().area(image))
        assertEquals(4000L * 3000L, whole.sumOf { it.area(image).run { width.toLong() * height } })
    }

    @Test
    fun `huge photos need few tiles`() {
        val huge = ZoomArea(Size(12_000f, 9_000f), Size(1080f, 2400f))
        for (scale in listOf(1f, 2f, 5f, 11f, 22f)) {
            val zoom = huge.transform(Zoom(), Offset(540f, 1200f), scale, Offset.Zero)
            val sample = sampleFor(huge.density(zoom))
            assertTrue(tilesFor(huge.visible(zoom), IntSize(12_000, 9_000), sample).size <= 60)
        }
    }

    @Test
    fun `turned photos are read from the right place`() {
        // Upright 30x40, the area is its top left corner.
        val image = IntSize(30, 40)
        val corner = IntRect(0, 0, 10, 5)
        assertEquals(corner, storedArea(corner, image, 0))
        assertEquals(IntRect(0, 20, 5, 30), storedArea(corner, image, 1))
        assertEquals(IntRect(20, 35, 30, 40), storedArea(corner, image, 2))
        assertEquals(IntRect(35, 0, 40, 10), storedArea(corner, image, 3))
    }
}
