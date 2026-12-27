package com.zetilace.gallery.ui.albums

import org.junit.Assert.assertEquals
import org.junit.Test

class SiblingPathTest {
    @Test
    fun `only the last name changes`() {
        assertEquals("Pictures/New", siblingPath("Pictures/Old", "New"))
        assertEquals("New", siblingPath("Old", "New"))
    }
}
