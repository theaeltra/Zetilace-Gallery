package com.zetilace.gallery.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What the user decided about folders. [pinned] is in the order in which they were pinned. */
data class FolderMarks(val pinned: List<FolderRef>, val hidden: Set<FolderRef>) {
    companion object {
        val None = FolderMarks(emptyList(), emptySet())
    }
}

/**
 * Favorites, pinned and hidden folders. Unlike the index, they cannot be made again, so every function throws if a
 * change cannot be saved. Lives as long as the process. Blocking, so keep it off the main thread.
 */
internal class UserData(file: File) {
    val handle: Long = NativeCore.nativeUserOpen(file.path.encodeToByteArray())

    fun folders(): FolderMarks = readFolderMarks(NativeCore.nativeUserFolders(handle))

    fun setPinned(folder: FolderRef, on: Boolean) = mark(PINNED, folder, on)

    fun setHidden(folder: FolderRef, on: Boolean) = mark(HIDDEN, folder, on)

    /** Old and new place of files that were moved. They stay favorites. */
    fun filesMoved(moves: List<Pair<FolderRef, FolderRef>>) =
        NativeCore.nativeUserMoved(handle, writePlaces(moves.flatMap { (from, to) -> listOf(from, to) }))

    /** Includes everything inside of the folder. */
    fun folderRenamed(old: FolderRef, new: FolderRef) = NativeCore.nativeUserFolderRenamed(
        handle,
        old.volume.encodeToByteArray(),
        old.path.encodeToByteArray(),
        new.path.encodeToByteArray(),
    )

    private fun mark(mark: Int, folder: FolderRef, on: Boolean) = NativeCore.nativeUserFolder(
        handle,
        mark,
        folder.volume.encodeToByteArray(),
        folder.path.encodeToByteArray(),
        on,
    )

    private companion object {
        // Known to `nativeUserFolder`.
        const val PINNED = 0
        const val HIDDEN = 1
    }
}

internal fun readFolderMarks(bytes: ByteArray): FolderMarks {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    return FolderMarks(pinned = data.readPlaces(), hidden = data.readPlaces().toSet())
}

/** Reads the format described at `write_places` in `wire.rs`. */
internal fun ByteBuffer.readPlaces(): List<FolderRef> = List(getInt()) { FolderRef(readText(), readText()) }

internal fun writePlaces(places: List<FolderRef>): ByteArray {
    val out = ByteArrayOutputStream()
    fun put(value: Int, bytes: Int) = repeat(bytes) { out.write(value ushr (8 * it)) }
    put(places.size, bytes = 4)
    for (text in places.flatMap { listOf(it.volume, it.path) }) {
        val encoded = text.encodeToByteArray()
        put(encoded.size, bytes = 2)
        out.write(encoded, 0, encoded.size)
    }
    return out.toByteArray()
}
