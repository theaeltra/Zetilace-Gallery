package com.zetilace.gallery.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Order matches `ops/wire.rs`. */
enum class FileAction { Copy, Move }

/** What to do if the wanted name is taken. Order matches `ops/wire.rs`. */
enum class ConflictChoice { KeepBoth, Skip, Replace }

/** Order matches `Reason` in `ops/failure.rs`. */
enum class FailureReason {
    Other,
    Cancelled,
    SourceMissing,
    SourceChanged,
    Unreadable,
    TargetMissing,
    NotWritable,
    NoSpace,
    TooLarge,
    BadName,
    NameTaken,
    SameFile,
    StorageGone,
    Damaged,
    Busy,
    ;

    internal companion object {
        fun of(value: Int): FailureReason = entries.getOrElse(value) { Other }
    }
}

/** Tells whether a file is still the same one. */
data class FileStamp(val bytes: Long, val modifiedMs: Long)

/**
 * [target] is the full path wanted for the result, including the file name. [replaces] is the file that the user was
 * asked about, if there was one.
 */
data class FileItem(
    val source: String,
    val target: String,
    val conflict: ConflictChoice = ConflictChoice.KeepBoth,
    val replaces: FileStamp? = null,
)

data class FileJob(val action: FileAction, val items: List<FileItem>)

sealed interface FileOutcome {
    data class Done(val path: String) : FileOutcome
    data object Skipped : FileOutcome

    /** The copy is complete, but the original could not be deleted. */
    data class CopiedOnly(val path: String, val reason: FailureReason) : FileOutcome

    /** The original is untouched. */
    data class Failed(val reason: FailureReason, val message: String) : FileOutcome
}

/** Reads and writes the formats described in `ops/wire.rs`. */
internal object FileJobFormat {
    fun write(job: FileJob, atomicRename: Boolean): ByteArray {
        val paths = job.items.map { it.source.encodeToByteArray() to it.target.encodeToByteArray() }
        val size = 6 + paths.sumOf { (source, target) -> 5 + source.size + target.size }
        val out = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        out.put(job.action.ordinal.toByte())
        out.put(if (atomicRename) 1 else 0)
        out.putInt(paths.size)
        paths.forEachIndexed { at, (source, target) ->
            out.put(job.items[at].conflict.ordinal.toByte())
            out.putPath(source)
            out.putPath(target)
        }
        return out.array()
    }

    fun readOutcomes(bytes: ByteArray): List<FileOutcome> {
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(data.getInt()) {
            val status = data.get().toInt()
            val reason = FailureReason.of(data.get().toInt())
            val path = data.readText()
            val message = data.readText()
            when (status) {
                0 -> FileOutcome.Done(path)
                1 -> FileOutcome.Skipped
                2 -> FileOutcome.CopiedOnly(path, reason)
                3 -> FileOutcome.Failed(reason, message)
                else -> error("Unknown outcome $status")
            }
        }
    }

    private fun ByteBuffer.putPath(path: ByteArray) {
        require(path.size <= 0xFFFF) { "Path is too long" }
        putShort(path.size.toShort())
        put(path)
    }
}
