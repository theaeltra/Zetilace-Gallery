package com.zetilace.gallery.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Order matches `nativeTrashChange`. */
internal enum class TrashAction { Put, Restore, Delete }

/** Days until files in the trash are deleted. Matches `ops/trash.rs`. */
const val TRASH_DAYS = 30

/** A file in the trash. */
data class TrashedFile(
    val path: String,
    /** The folder it came from, relative to the root of its volume. Null if unknown. */
    val origin: String?,
    /** Null if unknown. Such files are never deleted automatically. */
    val deletedMs: Long?,
    val modifiedS: Long,
    val size: Long,
    val kind: MediaKind,
) {
    val name: String get() = path.substringAfterLast('/')
}

/** Reads the format of `write_trash` in `ops/wire.rs`. */
internal fun readTrash(bytes: ByteArray): List<TrashedFile> {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    return List(data.getInt()) {
        val path = data.readText()
        val isKnown = data.get().toInt() != 0
        val origin = data.readText()
        TrashedFile(
            path = path,
            origin = origin.takeIf { isKnown },
            deletedMs = data.getLong().takeIf { it != MediaBatch.NO_DATE },
            modifiedS = data.getLong(),
            size = data.getLong(),
            kind = MediaKind.entries[data.get().toInt()],
        )
    }
}
