package com.zetilace.gallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaBatchTest {
    private val record = MediaRecord().apply {
        id = 0x0102030405060708
        modifiedS = 1_700_000_000
        size = 5_000_000_000
        durationMs = 1500
        width = 4000
        height = 3000
        quarterTurns = 3
        kind = MediaKind.Video
        path = "A/é.mp4"
    }

    /** The same bytes are decoded by a test in `batch.rs`. */
    @Test
    fun `layout matches Rust`() {
        val batch = MediaBatch(capacity = 100)
        assertTrue(batch.put(record))
        val bytes = ByteArray(batch.length) { batch.buffer.get(it) }
        assertEquals(
            "0807060504030201000000000000008000f153650000000000f2052a01000000" +
                "dc050000a00f0000b80b0000030001000800412fc3a92e6d7034",
            bytes.toHexString(),
        )
    }

    @Test
    fun `a full batch stays unchanged`() {
        val batch = MediaBatch(capacity = 100)
        assertTrue(batch.put(record))
        val length = batch.length
        assertFalse(batch.put(record))
        assertEquals(length, batch.length)
        batch.clear()
        assertTrue(batch.put(record))
    }

    /** Rust computes the same value to notice renamed files. */
    @Test
    fun `path hash matches Rust`() {
        assertEquals(-1_055_698_834, "/storage/a/é😀.jpg".hashCode())
    }
}
