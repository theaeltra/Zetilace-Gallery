package com.zetilace.gallery.core

import java.nio.ByteBuffer

/** Raw functions of `libzetilace.so`. See [MediaLibrary], [UserData] and [FileOps] for how to use them. */
internal object NativeCore {
    /** Loads the native library. Throws [UnsatisfiedLinkError] if the APK has none for this device. */
    fun load() {
        System.loadLibrary("zetilace")
    }

    @JvmStatic external fun nativeVersion(): String

    @JvmStatic external fun nativeLibraryOpen(path: ByteArray): Long
    @JvmStatic external fun nativeLibraryState(library: Long): LongArray
    @JvmStatic external fun nativeVolumeGeneration(library: Long, name: ByteArray, version: ByteArray): Long
    @JvmStatic external fun nativeMissingIds(library: Long, volume: ByteArray, ids: LongArray): LongArray
    @JvmStatic external fun nativeStaleIds(library: Long, volume: ByteArray, stamps: LongArray): LongArray
    @JvmStatic external fun nativeLibrarySave(library: Long)
    @JvmStatic external fun nativeAlbums(library: Long): ByteArray
    @JvmStatic external fun nativePaths(library: Long, volume: ByteArray, ids: LongArray): ByteArray

    @JvmStatic external fun nativeUserOpen(path: ByteArray): Long
    @JvmStatic external fun nativeUserFavorites(
        user: Long,
        library: Long,
        volume: ByteArray,
        ids: LongArray,
        on: Boolean,
    ): Boolean
    @JvmStatic external fun nativeUserFolder(
        user: Long,
        mark: Int,
        volume: ByteArray,
        folder: ByteArray,
        on: Boolean,
    ): Boolean
    @JvmStatic external fun nativeUserFolders(user: Long): ByteArray
    @JvmStatic external fun nativeUserFilesMove(user: Long, moves: ByteArray, isDone: Boolean): Boolean
    @JvmStatic external fun nativeUserFilesForget(user: Long, files: ByteArray): Boolean
    @JvmStatic external fun nativeUserFolderMove(
        user: Long,
        step: Int,
        volume: ByteArray,
        old: ByteArray,
        new: ByteArray,
    ): Boolean

    @JvmStatic external fun nativeSyncBegin(): Long
    @JvmStatic external fun nativeSyncVolume(sync: Long, name: ByteArray, root: ByteArray): Int
    @JvmStatic external fun nativeSyncAdd(sync: Long, volume: Int, records: ByteBuffer, length: Int): Int
    @JvmStatic external fun nativeSyncScan(sync: Long, volume: Int)
    @JvmStatic external fun nativeSyncFinish(
        sync: Long,
        volume: Int,
        retained: LongArray?,
        since: Long,
        version: ByteArray,
        generation: Long,
    )
    @JvmStatic external fun nativeSyncCommit(library: Long, sync: Long, dropMissing: Boolean): Long
    @JvmStatic external fun nativeSyncClose(sync: Long)

    @JvmStatic external fun nativeViewOpen(
        library: Long,
        user: Long,
        sortBy: Int,
        descending: Boolean,
        filter: Int,
        volume: ByteArray?,
        folder: ByteArray?,
        zone: LongArray,
        search: ByteArray,
    ): Long
    @JvmStatic external fun nativeViewSize(view: Long): Int
    @JvmStatic external fun nativeViewItems(view: Long, items: ByteBuffer)
    @JvmStatic external fun nativeViewRows(view: Long, columns: Int): LongArray
    @JvmStatic external fun nativeViewSections(view: Long): LongArray
    @JvmStatic external fun nativeViewVolumes(view: Long): ByteArray
    @JvmStatic external fun nativeViewPath(view: Long, index: Int): ByteArray
    @JvmStatic external fun nativeViewClose(view: Long)

    @JvmStatic external fun nativeProgressOpen(): Long
    @JvmStatic external fun nativeProgressState(progress: Long): LongArray
    @JvmStatic external fun nativeProgressCancel(progress: Long)
    @JvmStatic external fun nativeProgressClose(progress: Long)

    @JvmStatic external fun nativeJobCheck(job: ByteArray): LongArray
    @JvmStatic external fun nativeJobRun(
        progress: Long,
        job: ByteArray,
        journal: ByteArray,
        files: CardFiles?,
        cards: ByteArray,
    ): ByteArray
    @JvmStatic external fun nativeRecover(
        journal: ByteArray,
        roots: ByteArray,
        files: CardFiles?,
        cards: ByteArray,
    ): ByteArray
    @JvmStatic external fun nativeFolderCreate(
        parent: ByteArray,
        name: ByteArray,
        files: CardFiles?,
        cards: ByteArray,
    ): ByteArray
    @JvmStatic external fun nativeFolderRename(
        folder: ByteArray,
        name: ByteArray,
        files: CardFiles?,
        cards: ByteArray,
    ): ByteArray
    @JvmStatic external fun nativeTrashChange(
        progress: Long,
        action: Int,
        paths: ByteArray,
        nowMs: Long,
        atomicRename: Boolean,
        journal: ByteArray,
        roots: ByteArray,
        files: CardFiles?,
        cards: ByteArray,
    ): ByteArray
    @JvmStatic external fun nativeTrashList(roots: ByteArray): ByteArray
    @JvmStatic external fun nativeTrashClean(
        nowMs: Long,
        journal: ByteArray,
        ages: ByteArray,
        roots: ByteArray,
        files: CardFiles?,
        cards: ByteArray,
    ): Int
    @JvmStatic external fun nativeIsFolderName(name: ByteArray): Boolean
    @JvmStatic external fun nativeFreeSpace(folder: ByteArray): Long
}
