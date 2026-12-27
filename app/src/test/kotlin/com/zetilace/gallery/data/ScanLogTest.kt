package com.zetilace.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanLogTest {
    private val entry = ScanEntry(removed = listOf("/s/a\nb.jpg", "/s/-é.jpg"), added = listOf("/s/New/+.jpg"))

    @Test
    fun `any path survives`() {
        assertEquals(entry, decodeScan(encodeScan(entry)))
        assertEquals(ScanEntry(emptyList(), emptyList()), decodeScan(ByteArray(0)))
    }

    @Test
    fun `a path that was cut off is left out`() {
        val data = encodeScan(entry)
        assertEquals(entry.copy(added = emptyList()), decodeScan(data.copyOf(data.size - 1)))
    }
}
