package com.zetilace.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaDetailsTest {
    @Test
    fun `camera name does not repeat the maker`() {
        assertEquals("Google Pixel 6", cameraName("Google", "Pixel 6"))
        assertEquals("Canon EOS R5", cameraName("Canon", "Canon EOS R5"))
        assertEquals("samsung SM-S911B", cameraName(" samsung ", "SM-S911B "))
    }

    @Test
    fun `camera name works with missing parts`() {
        assertEquals("Pixel 6", cameraName(null, "Pixel 6"))
        assertEquals("Google", cameraName("Google", null))
        assertNull(cameraName(null, " "))
    }
}
