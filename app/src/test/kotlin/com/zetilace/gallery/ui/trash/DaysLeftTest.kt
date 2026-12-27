package com.zetilace.gallery.ui.trash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DaysLeftTest {
    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun `counts down from thirty`() {
        assertEquals(30, daysLeft(0, 0))
        assertEquals(30, daysLeft(0, 1))
        assertEquals(29, daysLeft(0, day))
        assertEquals(1, daysLeft(0, 30 * day - 1))
        assertEquals(0, daysLeft(0, 40 * day))
        assertEquals(30, daysLeft(5 * day, 0))
        assertNull(daysLeft(null, day))
    }
}
