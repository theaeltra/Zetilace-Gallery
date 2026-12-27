package com.zetilace.gallery.core

import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One media file as read from MediaStore. Reused between rows. */
internal class MediaRecord {
    var id = 0L
    var takenMs = MediaBatch.NO_DATE
    var modifiedS = 0L
    var size = 0L
    var durationMs = 0
    var width = 0
    var height = 0
    var quarterTurns = 0
    var kind = MediaKind.Photo

    /** Relative to the root of the volume. */
    var path = ""
}

/** Encodes records for `batch.rs`, which documents the layout. */
internal class MediaBatch(capacity: Int = 256 * 1024) {
    val buffer: ByteBuffer = ByteBuffer.allocateDirect(capacity).order(ByteOrder.LITTLE_ENDIAN)
    val length: Int get() = buffer.position()

    /** Returns false, leaving the batch unchanged, if the record does not fit. */
    fun put(record: MediaRecord): Boolean {
        val path = record.path.encodeToByteArray()
        if (path.size > MAX_PATH || buffer.remaining() < HEADER_LEN + path.size) return false
        buffer.putLong(record.id)
            .putLong(record.takenMs)
            .putLong(record.modifiedS)
            .putLong(record.size)
            .putInt(record.durationMs)
            .putInt(record.width)
            .putInt(record.height)
            .putShort(record.quarterTurns.toShort())
            .put(record.kind.ordinal.toByte())
            .put(0)
            .putShort(path.size.toShort())
            .put(path)
        return true
    }

    fun clear() {
        // ByteBuffer.clear() has a different return type before Android 14.
        val plain: Buffer = buffer
        plain.clear()
    }

    companion object {
        const val NO_DATE = Long.MIN_VALUE
        private const val HEADER_LEN = 50
        private const val MAX_PATH = 0xFFFF
    }
}
