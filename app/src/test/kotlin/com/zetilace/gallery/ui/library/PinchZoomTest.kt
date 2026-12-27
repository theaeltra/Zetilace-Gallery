package com.zetilace.gallery.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchZoomTest {
    private val columns = listOf(3, 4, 5, 7)

    private fun check(level: Int, scale: Float, step: ZoomStep) {
        assertEquals(level, step.level)
        assertEquals(scale, step.scale, 0.001f)
    }

    @Test
    fun `small changes only scale`() {
        check(0, 0.86f, zoomStep(0, 0.86f, columns))
        check(1, 1.15f, zoomStep(1, 1.15f, columns))
    }

    @Test
    fun `photos keep their size on screen when the columns change`() {
        check(1, 0.8f * 4 / 3, zoomStep(0, 0.8f, columns))
        check(0, 1.25f * 3 / 4, zoomStep(1, 1.25f, columns))
    }

    @Test
    fun `a change is not undone at the same finger distance`() {
        for (level in 0 until columns.lastIndex) {
            var scale = 1f
            while (zoomStep(level, scale, columns).level == level) scale -= 0.001f
            val step = zoomStep(level, scale, columns)
            assertEquals(level + 1, zoomStep(step.level, step.scale, columns).level)
        }
    }

    @Test
    fun `the ends give way a little`() {
        check(0, 1.1f, zoomStep(0, 2f, columns))
        check(3, 0.9f, zoomStep(3, 0.5f, columns))
    }
}
