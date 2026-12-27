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

/** When a folder gets another name. Order matches `nativeUserFolderMove`. */
internal enum class FolderStep {
    /** Marks both places, so that nothing is lost if the process dies. */
    Before,
    Failed,

    /** The index knows the new name, so the old one can be forgotten. */
    Known,
}

/**
 * Favorites, pinned and hidden folders. Unlike the index, they cannot be made again, so every function throws if a
 * change cannot be saved, and otherwise returns whether anything is different now. Lives as long as the process.
 * Blocking, so keep it off the main thread.
 */
internal class UserData(file: File) {
    val handle: Long = NativeCore.nativeUserOpen(file.path.encodeToByteArray())

    fun folders(): FolderMarks = readFolderMarks(NativeCore.nativeUserFolders(handle))

    fun setPinned(folder: FolderRef, on: Boolean): Boolean = mark(PINNED, folder, on)

    fun setHidden(folder: FolderRef, on: Boolean): Boolean = mark(HIDDEN, folder, on)

    /** Old and new place of files, which stay favorites. The old places are only forgotten if [isDone]. */
    fun filesMove(moves: List<Pair<FolderRef, FolderRef>>, isDone: Boolean): Boolean = NativeCore.nativeUserFilesMove(
        handle,
        writePlaces(moves.flatMap { (from, to) -> listOf(from, to) }),
        isDone,
    )

    /** What is at these places from now on is no favorite. */
    fun filesForget(files: List<FolderRef>): Boolean = NativeCore.nativeUserFilesForget(handle, writePlaces(files))

    /** Includes everything inside of the folder. */
    fun folderMove(step: FolderStep, old: FolderRef, new: FolderRef): Boolean = NativeCore.nativeUserFolderMove(
        handle,
        step.ordinal,
        old.volume.encodeToByteArray(),
        old.path.encodeToByteArray(),
        new.path.encodeToByteArray(),
    )

    private fun mark(mark: Int, folder: FolderRef, on: Boolean): Boolean = NativeCore.nativeUserFolder(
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
