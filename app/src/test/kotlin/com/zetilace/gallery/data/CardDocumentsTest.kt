package com.zetilace.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardDocumentsTest {
    @Test
    fun `documents are named by card and path`() {
        assertEquals("1234-5678:Pictures/A b/c.jpg", documentId("/storage/1234-5678/Pictures/A b/c.jpg"))
        assertEquals("1234-5678:", documentId("/storage/1234-5678"))
        assertEquals("1234-5678", cardOf("/storage/1234-5678/a.jpg"))
    }

    @Test
    fun `other paths are not on a card`() {
        assertNull(cardOf("/sdcard/a.jpg"))
        assertNull(documentId("/storage/"))
    }
}
