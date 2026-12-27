package com.zetilace.gallery.core

import android.os.Build
import java.io.File

/** Answer to whether a job can start. [conflicts] are the items whose wanted name is taken. */
sealed interface JobCheck {
    data class Ready(val neededBytes: Long, val freeBytes: Long, val conflicts: List<Int>) : JobCheck
    data class Impossible(val reason: FailureReason) : JobCheck
}

/** File operations of the native core. Blocking, and only usable once the library is loaded. */
internal object FileOps {
    fun check(job: FileJob): JobCheck {
        val values = NativeCore.nativeJobCheck(encode(job))
        if (values[0] < 0) return JobCheck.Impossible(FailureReason.of(values[1].toInt()))
        return JobCheck.Ready(values[0], values[1], values.drop(2).map { it.toInt() })
    }

    fun run(job: FileJob, progress: FileProgress, journal: File, cards: CardFiles): List<FileOutcome> =
        FileJobFormat.readOutcomes(
            NativeCore.nativeJobRun(
                progress.handle,
                encode(job),
                journal.path.encodeToByteArray(),
                cards,
                lines(cards.roots),
            ),
        )

    /**
     * Cleans up after jobs that were interrupted. Call before the first job of a process, and again when a volume
     * is mounted. Returns the paths of files that became visible again.
     */
    fun recover(journal: File, roots: List<String>, cards: CardFiles): List<String> {
        val restored = NativeCore.nativeRecover(
            journal.path.encodeToByteArray(),
            lines(roots),
            cards,
            lines(cards.roots),
        )
        return FileJobFormat.readOutcomes(restored).mapNotNull { (it as? FileOutcome.Done)?.path }
    }

    fun createFolder(parent: String, name: String, cards: CardFiles): FileOutcome =
        FileJobFormat.readOutcomes(
            NativeCore.nativeFolderCreate(
                parent.encodeToByteArray(),
                name.encodeToByteArray(),
                cards,
                lines(cards.roots),
            ),
        ).single()

    fun renameFolder(folder: String, name: String, cards: CardFiles): FileOutcome =
        FileJobFormat.readOutcomes(
            NativeCore.nativeFolderRename(
                folder.encodeToByteArray(),
                name.encodeToByteArray(),
                cards,
                lines(cards.roots),
            ),
        ).single()

    /** [roots] are the mounted volumes, here and below. Files stay on their volume. */
    fun changeTrash(
        action: TrashAction,
        paths: List<String>,
        progress: FileProgress,
        journal: File,
        roots: List<String>,
        cards: CardFiles,
    ): List<FileOutcome> = FileJobFormat.readOutcomes(
        NativeCore.nativeTrashChange(
            progress.handle,
            action.ordinal,
            paths.joinToString("\u0000").encodeToByteArray(),
            System.currentTimeMillis(),
            canRenameAtomically,
            journal.path.encodeToByteArray(),
            lines(roots),
            cards,
            lines(cards.roots),
        ),
    )

    /** Newest first. */
    fun listTrash(roots: List<String>): List<TrashedFile> = readTrash(NativeCore.nativeTrashList(lines(roots)))

    /**
     * Deletes what has been in the trash for [TRASH_DAYS]. The file [ages] remembers how long the app has known it, in
     * case the clock is wrong. Returns the number of files.
     */
    fun cleanTrash(journal: File, ages: File, roots: List<String>, cards: CardFiles): Int = NativeCore.nativeTrashClean(
        System.currentTimeMillis(),
        journal.path.encodeToByteArray(),
        ages.path.encodeToByteArray(),
        lines(roots),
        cards,
        lines(cards.roots),
    )

    fun isFolderName(name: String): Boolean = NativeCore.nativeIsFolderName(name.encodeToByteArray())

    /** Null if unknown. */
    fun freeSpace(folder: String): Long? =
        NativeCore.nativeFreeSpace(folder.encodeToByteArray()).takeIf { it >= 0 }

    private fun lines(paths: List<String>) = paths.joinToString("\n").encodeToByteArray()

    /** Before Android 11, the system kills apps that call `renameat2`. */
    private val canRenameAtomically = Build.VERSION.SDK_INT >= 30

    private fun encode(job: FileJob) = FileJobFormat.write(job, atomicRename = canRenameAtomically)
}

/** Progress of one job. It can be read and cancelled from any thread until it is closed. */
internal class FileProgress : AutoCloseable {
    internal val handle = NativeCore.nativeProgressOpen()

    data class State(val items: Int, val bytes: Long, val totalBytes: Long)

    fun state(): State {
        val (items, bytes, total) = NativeCore.nativeProgressState(handle)
        return State(items.toInt(), bytes, total)
    }

    fun cancel() = NativeCore.nativeProgressCancel(handle)

    override fun close() = NativeCore.nativeProgressClose(handle)
}
