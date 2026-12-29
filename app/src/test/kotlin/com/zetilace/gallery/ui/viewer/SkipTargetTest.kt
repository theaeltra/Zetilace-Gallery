package com.zetilace.gallery.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class SkipTargetTest {
    @Test
    fun `stays inside the video`() {
        assertEquals(30_000L, skipTarget(20_000, 10_000, 60_000))
        assertEquals(10_000L, skipTarget(20_000, -10_000, 60_000))
        assertEquals(0L, skipTarget(3_000, -5_000, 60_000))
        assertEquals(60_000L, skipTarget(58_000, 5_000, 60_000))
    }

    @Test
    fun `works before the duration is known`() {
        assertEquals(15_000L, skipTarget(10_000, 5_000, 0))
        assertEquals(0L, skipTarget(3_000, -5_000, 0))
    }
}
