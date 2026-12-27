package com.zetilace.gallery.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The media index. It lives as long as the process. Blocking, so keep it off the main thread. Without [user], there
 * are no favorites and no hidden folders.
 */
internal class MediaLibrary(cache: File, private val user: UserData? = null) {
    private val handle = NativeCore.nativeLibraryOpen(cache.path.encodeToByteArray())

    /** Increases whenever the media changes. */
    val generation: Long get() = NativeCore.nativeLibraryState(handle)[0]
    val count: Int get() = NativeCore.nativeLibraryState(handle)[1].toInt()

    /** Generation of the last complete scan, or -1 if there is none for this version. */
    fun volumeGeneration(name: String, version: String): Long =
        NativeCore.nativeVolumeGeneration(handle, name.encodeToByteArray(), version.encodeToByteArray())

    /** Those of [ids] that are not in the library. */
    fun missingIds(volume: String, ids: LongArray): LongArray =
        NativeCore.nativeMissingIds(handle, volume.encodeToByteArray(), ids)

    /** [stamps] holds id, modified seconds, size and path hash code of each item on the volume. */
    fun staleIds(volume: String, stamps: LongArray): LongArray =
        NativeCore.nativeStaleIds(handle, volume.encodeToByteArray(), stamps)

    fun sync(): LibrarySync = LibrarySync(handle)

    fun view(query: LibraryQuery): LibraryView = LibraryView.open(handle, user?.handle ?: 0, query)

    /** Throws if this cannot be saved, and otherwise returns whether anything is different now. */
    fun setFavorites(user: UserData, volume: String, ids: LongArray, on: Boolean): Boolean =
        NativeCore.nativeUserFavorites(user.handle, handle, volume.encodeToByteArray(), ids, on)

    fun albums(): AlbumList = readAlbums(NativeCore.nativeAlbums(handle))

    /** Absolute paths, with null for unknown items. */
    fun paths(volume: String, ids: LongArray): List<String?> {
        val data = ByteBuffer.wrap(NativeCore.nativePaths(handle, volume.encodeToByteArray(), ids))
        data.order(ByteOrder.LITTLE_ENDIAN)
        return List(ids.size) { data.readText().ifEmpty { null } }
    }

    fun save() = NativeCore.nativeLibrarySave(handle)
}

/** Collects changes and applies them at once. Volumes that are not finished keep their items. */
internal class LibrarySync(private val library: Long) : AutoCloseable {
    private val handle = NativeCore.nativeSyncBegin()
    private val batch = MediaBatch()
    private var batchVolume = -1

    fun volume(name: String, root: String): Int =
        NativeCore.nativeSyncVolume(handle, name.encodeToByteArray(), root.encodeToByteArray())

    fun add(volume: Int, record: MediaRecord) {
        if (volume != batchVolume) {
            flush()
            batchVolume = volume
        }
        if (!batch.put(record)) {
            flush()
            check(batch.put(record)) { "Path is too long" }
        }
    }

    /** Adds all media found in the folders of a volume that MediaStore does not know. */
    fun scan(volume: Int) = NativeCore.nativeSyncScan(handle, volume)

    /** Everything on the volume was added. Known items that were not are removed. */
    fun finishAll(volume: Int, version: String, generation: Long) {
        flush()
        NativeCore.nativeSyncFinish(handle, volume, null, 0, version.encodeToByteArray(), generation)
    }

    /** Changes after generation [since] were added. Known items outside [retained] are removed. */
    fun finishChanges(volume: Int, retained: LongArray, since: Long, version: String, generation: Long) {
        flush()
        NativeCore.nativeSyncFinish(handle, volume, retained, since, version.encodeToByteArray(), generation)
    }

    /** With [dropMissing], volumes that were not mentioned are removed. */
    fun commit(dropMissing: Boolean) {
        flush()
        NativeCore.nativeSyncCommit(library, handle, dropMissing)
    }

    override fun close() = NativeCore.nativeSyncClose(handle)

    private fun flush() {
        if (batch.length > 0) {
            NativeCore.nativeSyncAdd(handle, batchVolume, batch.buffer, batch.length)
            batch.clear()
        }
    }
}
