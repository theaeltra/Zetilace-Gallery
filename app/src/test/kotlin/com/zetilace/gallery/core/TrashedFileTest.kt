package com.zetilace.gallery.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TrashedFileTest {
    /** The same bytes are written by a test in `ops/wire.rs`. */
    @Test
    fun `the trash is read as Rust writes it`() {
        val bytes = (
            "0200000003002fc3a9010100610201000000000000ffffffffffffffff030000000000000001" +
                "02002f620000000201000000000000ffffffffffffffff030000000000000000"
            ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(
            listOf(
                TrashedFile("/\u00e9", "a", 0x0102, -1, 3, MediaKind.Video),
                TrashedFile("/b", null, 0x0102, -1, 3, MediaKind.Photo),
            ),
            readTrash(bytes),
        )
    }
}
