package com.zetilace.gallery.data

import android.content.Context
import android.util.Log
import com.zetilace.gallery.core.CardFiles
import com.zetilace.gallery.core.ConflictChoice
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.FileJob
import com.zetilace.gallery.core.FileItem
import com.zetilace.gallery.core.FileOps
import com.zetilace.gallery.core.FileOutcome
import com.zetilace.gallery.core.FileProgress
import com.zetilace.gallery.core.FileStamp
import com.zetilace.gallery.core.JobCheck
import com.zetilace.gallery.core.TrashAction
import com.zetilace.gallery.core.TrashedFile
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class JobKind {
    Copy,
    Move,
    MoveBack,

    /** Into the trash. */
    Trash,
    Restore,

    /** Out of the trash, for good. */
    Delete,
}

/**
 * [target] is the name of the folder for texts, if files are copied or moved. Items that go into the trash have an
 * empty target. For those that are deleted, it is the place they came from.
 */
data class FileWork(val kind: JobKind, val items: List<FileItem>, val target: String? = null)

/** [items] of [count] are finished. [target] is the name of the folder, if there is a single one. */
data class RunningJob(
    val kind: JobKind,
    val target: String?,
    val count: Int,
    val items: Int = 0,
    val bytes: Long = 0,
    val totalBytes: Long = 0,
    val isCancelling: Boolean = false,
)

data class JobSummary(
    val id: Long,
    val kind: JobKind,
    /** Name of the folder, if there is a single one. */
    val target: String?,
    val done: Int,
    val skipped: Int,
    /** Copied, but the originals could not be deleted. */
    val copiedOnly: Int,
    val failures: Map<FailureReason, Int>,
    /** Puts the files back. Null if that is not possible. */
    val undo: FileWork?,
)

/** Changes files, one job after another, for as long as the process lives. */
class FileJobs internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val media: MediaRepository,
    private val scans: ScanLog,
    private val cards: CardFiles,
) {
    private val _running = MutableStateFlow<RunningJob?>(null)
    val running: StateFlow<RunningJob?> = _running.asStateFlow()

    private val _summaries = MutableStateFlow<List<JobSummary>>(emptyList())

    /** Results that were not dismissed yet, oldest first. */
    val summaries: StateFlow<List<JobSummary>> = _summaries.asStateFlow()

    private val _trashChanges = MutableStateFlow(0)

    /** Changes when files may have come into or out of the trash. */
    val trashChanges: StateFlow<Int> = _trashChanges.asStateFlow()

    private val pending = AtomicInteger()

    /** True until MediaStore knows about all changes. */
    val isBusy: Boolean get() = pending.get() > 0

    private val journal = File(context.filesDir, "journal")
    private val trashAges = File(context.filesDir, "trash.ages")
    private val turn = Mutex()
    private val ids = AtomicLong()

    /** Jobs started before the last [cancelAll] do not run. */
    private val round = AtomicInteger()

    private val progressLock = Any()
    private var progress: FileProgress? = null

    init {
        scope.launch(Dispatchers.IO) {
            combine(media.access, media.state, media.volumes) { access, state, volumes ->
                volumes.takeIf { access == MediaAccess.Full && state is LibraryState.Ready }
            }.distinctUntilChanged().collect { volumes ->
                if (volumes.isNullOrEmpty()) return@collect
                turn.withLock {
                    recover()
                    cleanTrash()
                }
                scans.catchUp()
            }
        }
    }

    /**
     * Call while the app is visible, because the service cannot be started otherwise. The result is true if all items
     * are done.
     */
    fun start(work: FileWork): Deferred<Boolean> {
        val isDone = CompletableDeferred<Boolean>()
        pending.incrementAndGet()
        val started = round.get()
        scope.launch(Dispatchers.IO) {
            try {
                val finished = turn.withLock { run(work, started) }
                isDone.complete(finished.isDone)
                // The next job does not have to wait for this.
                scans.finish(finished.scan, finished.changed)
                media.filesMoved(finished.moves)
            } finally {
                isDone.complete(false)
                pending.decrementAndGet()
            }
        }
        FileJobService.start(context)
        return isDone
    }

    suspend fun check(job: FileJob): JobCheck = withContext(Dispatchers.IO) { FileOps.check(job) }

    /** Notes which files are in the way of the items at [conflicts], so that only these can be replaced. */
    suspend fun stamped(job: FileJob, conflicts: List<Int>): FileJob = withContext(Dispatchers.IO) {
        val items = job.items.toMutableList()
        for (at in conflicts) items[at] = items[at].copy(replaces = stampOf(items[at].target))
        job.copy(items = items)
    }

    /** Everything in the trash of the mounted volumes, newest first. Needs [LibraryState.Ready]. */
    suspend fun trash(): List<TrashedFile> = withContext(Dispatchers.IO) { FileOps.listTrash(roots()) }

    /** Finished files stay where they are, the rest remains untouched. */
    fun cancel() {
        _running.update { it?.copy(isCancelling = true) }
        synchronized(progressLock) { progress?.cancel() }
    }

    fun cancelAll() {
        round.incrementAndGet()
        cancel()
    }

    fun undo(summary: JobSummary) {
        dismiss(summary.id)
        summary.undo?.let(::start)
    }

    fun dismiss(id: Long) = _summaries.update { all -> all.filter { it.id != id } }

    /** What is left to do outside of [turn]. */
    private class Finished(
        val isDone: Boolean,
        val scan: File?,
        val changed: List<String>,
        val moves: List<FileMove>,
    )

    private suspend fun run(work: FileWork, started: Int): Finished {
        recover()
        return when (work.kind) {
            JobKind.Copy, JobKind.Move, JobKind.MoveBack -> transfer(work, started)
            JobKind.Trash -> changeTrash(work, TrashAction.Put, started)
            JobKind.Restore -> changeTrash(work, TrashAction.Restore, started)
            JobKind.Delete -> changeTrash(work, TrashAction.Delete, started)
        }
    }

    private suspend fun transfer(work: FileWork, started: Int): Finished {
        val isMove = work.kind != JobKind.Copy
        val wanted = FileJob(if (isMove) FileAction.Move else FileAction.Copy, work.items)
        // The jobs before this one may have changed the folder since the user was asked.
        val job = keepChanged(wanted, ::stampOf)
        // Asked before the job, because a card may be gone afterwards.
        val volumes = mediaVolumes(context)
        fun moves(paths: List<Pair<String, String>>) = paths.mapNotNull { (from, to) ->
            placeOf(from, volumes)?.let { old -> placeOf(to, volumes)?.let { new -> FileMove(from, old, new) } }
        }
        var scan: File? = null
        var expected = emptyList<String?>()
        val outcomes = if (started == round.get()) {
            scan = scans.open(
                removed = if (isMove) job.items.map { it.source } else emptyList(),
                added = job.items.map { it.target },
            )
            if (isMove) {
                expected = expectedPaths(job) { File(it).exists() }
                val pairs = job.items.zip(expected) { item, to -> to?.let { item.source to it } }
                media.filesMove(moves(pairs.filterNotNull()))
            }
            execute(work, started) { FileOps.run(job, it, journal, cards) }
        } else {
            cancelled(work)
        }
        val moved = moves(movedFiles(job, outcomes))
        val wrong = wrongFavorites(job, outcomes, expected)
        media.filesForget(wrong.mapNotNull { placeOf(it, volumes) })
        media.filesMove(moved)
        val undo = if (work.kind == JobKind.Move) undoOf(job, outcomes, volumes.map { it.root }) else null
        report(work, outcomes, undo?.let { FileWork(JobKind.MoveBack, it.items) })
        return Finished(outcomes.all { it is FileOutcome.Done }, scan, changedPaths(job, outcomes), moved)
    }

    /** Favorites stay marked at the place a file came from, so that it is one again when it returns. */
    private suspend fun changeTrash(work: FileWork, action: TrashAction, started: Int): Finished {
        val sources = work.items.map { it.source }
        var scan: File? = null
        val outcomes = if (started == round.get()) {
            scan = when (action) {
                TrashAction.Put -> scans.open(removed = sources, added = emptyList())
                TrashAction.Restore -> scans.open(removed = emptyList(), added = work.items.map { it.target })
                TrashAction.Delete -> null
            }
            execute(work, started) { FileOps.changeTrash(action, sources, it, journal, roots(), cards) }
        } else {
            cancelled(work)
        }
        _trashChanges.update { it + 1 }
        if (action == TrashAction.Delete) {
            forgetFavorites(work.items.zip(outcomes).filter { it.second is FileOutcome.Done }.map { it.first.target })
        }
        report(work, outcomes, restoreOf(work, outcomes))
        return Finished(outcomes.all { it is FileOutcome.Done }, scan, trashPaths(work, outcomes), emptyList())
    }

    /**
     * A new file is not a favorite just because it takes the place of a deleted one. Another file from the same place
     * may still be in the trash.
     */
    private suspend fun forgetFavorites(paths: List<String>) {
        if (paths.isEmpty()) return
        val volumes = mediaVolumes(context)
        val waiting = FileOps.listTrash(volumes.map { it.root }).mapTo(HashSet()) { restoreItem(it).target }
        media.filesForget(paths.filterNot { it in waiting || File(it).exists() }.mapNotNull { placeOf(it, volumes) })
    }

    private fun report(work: FileWork, outcomes: List<FileOutcome>, undo: FileWork?) {
        outcomes.forEach {
            if (it is FileOutcome.Failed && it.reason != FailureReason.Cancelled) {
                Log.w(TAG, "${work.kind} failed: ${it.reason} ${it.message}")
            }
        }
        _summaries.update { it + summaryOf(ids.incrementAndGet(), work, outcomes, undo) }
    }

    private fun cancelled(work: FileWork) = work.items.map { FileOutcome.Failed(FailureReason.Cancelled, "") }

    private suspend fun execute(
        work: FileWork,
        started: Int,
        change: (FileProgress) -> List<FileOutcome>,
    ): List<FileOutcome> = coroutineScope {
        val current = FileProgress()
        _running.value = RunningJob(work.kind, work.target, work.items.size)
        synchronized(progressLock) { progress = current }
        // Cancelled before there was something to cancel.
        if (started != round.get()) cancel()
        val updates = launch {
            while (true) {
                val state = current.state()
                _running.update { it?.copy(items = state.items, bytes = state.bytes, totalBytes = state.totalBytes) }
                delay(PROGRESS_MS)
            }
        }
        val outcomes = try {
            change(current)
        } catch (e: RuntimeException) {
            // Only thrown if the journal cannot be written, which is before any file is touched.
            Log.e(TAG, "Could not start", e)
            work.items.map { FileOutcome.Failed(FailureReason.Other, "") }
        } finally {
            updates.cancelAndJoin()
            synchronized(progressLock) { progress = null }
            current.close()
            _running.value = null
        }
        // What could not be put back on a card may work now, instead of at the next job.
        if (outcomes.any { it is FileOutcome.Failed }) recover()
        outcomes
    }

    private fun roots() = mediaVolumes(context).map { it.root }

    /** Holds [turn]. */
    private suspend fun cleanTrash() {
        val roots = roots()
        val deleted = try {
            val before = FileOps.listTrash(roots)
            val count = FileOps.cleanTrash(journal, trashAges, roots, cards)
            val left = if (count > 0) FileOps.listTrash(roots).mapTo(HashSet()) { it.path } else return
            before.filter { it.path !in left }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not clean up the trash", e)
            return
        }
        _trashChanges.update { it + 1 }
        forgetFavorites(deleted.map { restoreItem(it).target })
    }

    /** Holds [turn]. Repeated before every job, because what is left on a removed card has to wait for its return. */
    private fun recover() {
        val restored = try {
            FileOps.recover(journal, roots(), cards)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not clean up after an interrupted job", e)
            emptyList()
        }
        if (restored.isNotEmpty()) scope.launch { scans.finish(null, restored) }
    }

    private companion object {
        const val TAG = "FileJobs"
        const val PROGRESS_MS = 100L
    }
}

private fun stampOf(path: String): FileStamp? =
    File(path).run { if (exists()) FileStamp(length(), lastModified()) else null }

/** Files are only replaced if they are the ones that the user was asked about. Otherwise both are kept. */
internal fun keepChanged(job: FileJob, stampOf: (path: String) -> FileStamp?): FileJob = job.copy(
    items = job.items.map { item ->
        val isAgreed = item.conflict != ConflictChoice.Replace ||
            (item.replaces != null && item.replaces == stampOf(item.target))
        if (isAgreed) item else item.copy(conflict = ConflictChoice.KeepBoth)
    },
)

private fun summaryOf(id: Long, work: FileWork, outcomes: List<FileOutcome>, undo: FileWork?) =
    JobSummary(
        id = id,
        kind = work.kind,
        target = work.target,
        done = outcomes.count { it is FileOutcome.Done },
        skipped = outcomes.count { it is FileOutcome.Skipped },
        copiedOnly = outcomes.count { it is FileOutcome.CopiedOnly },
        failures = outcomes.filterIsInstance<FileOutcome.Failed>().groupingBy { it.reason }.eachCount(),
        undo = undo,
    )

/** Old and new path of each file that is no longer where it was. */
internal fun movedFiles(job: FileJob, outcomes: List<FileOutcome>): List<Pair<String, String>> =
    if (job.action != FileAction.Move) emptyList() else job.items.zip(outcomes).mapNotNull { (item, outcome) ->
        (outcome as? FileOutcome.Done)?.let { item.source to it.path }
    }

/** Where each file will most likely be after a move. Null if it may replace another file or is skipped. */
internal fun expectedPaths(job: FileJob, exists: (path: String) -> Boolean): List<String?> = job.items.map { item ->
    when {
        !exists(item.target) -> item.target
        item.conflict != ConflictChoice.KeepBoth -> null
        else -> generateSequence(1) { it + 1 }.map { numbered(item.target, it) }.first { !exists(it) }
    }
}

/** Like `numbered` in `ops/name.rs`, apart from very long names. */
private fun numbered(path: String, number: Int): String {
    val dot = path.lastIndexOf('.')
    val end = if (dot > path.lastIndexOf('/') + 1) dot else path.length
    return "${path.substring(0, end)} ($number)${path.substring(end)}"
}

/**
 * Paths that may be marked because of another file: replaced ones, and those in [expected], which were marked before
 * the job, if the file did not get there.
 */
internal fun wrongFavorites(job: FileJob, outcomes: List<FileOutcome>, expected: List<String?>): List<String> =
    job.items.zip(outcomes).withIndex().mapNotNull { (at, result) ->
        val (item, outcome) = result
        val path = (outcome as? FileOutcome.Done)?.path
        val marked = expected.getOrNull(at)
        when {
            marked != null && marked != path -> marked
            path == item.target && item.conflict == ConflictChoice.Replace -> path
            else -> null
        }
    }

/** Null unless every file was moved within one volume and nothing was replaced. */
internal fun undoOf(job: FileJob, outcomes: List<FileOutcome>, roots: List<String>): FileJob? {
    if (job.action != FileAction.Move || job.items.any { it.conflict == ConflictChoice.Replace }) return null
    fun rootOf(path: String) = roots.find { path.startsWith("$it/") }
    val moved = job.items.zip(outcomes).mapNotNull { (item, outcome) ->
        (outcome as? FileOutcome.Done)?.let { FileItem(source = it.path, target = item.source) }
    }
    if (moved.isEmpty()) return null
    if (moved.any { rootOf(it.source) == null || rootOf(it.source) != rootOf(it.target) }) return null
    return FileJob(FileAction.Move, moved)
}

internal fun changedPaths(job: FileJob, outcomes: List<FileOutcome>): List<String> = buildList {
    for ((item, outcome) in job.items.zip(outcomes)) {
        when (outcome) {
            is FileOutcome.Done -> {
                add(outcome.path)
                if (job.action == FileAction.Move) add(item.source)
            }
            is FileOutcome.CopiedOnly -> add(outcome.path)
            is FileOutcome.Failed -> if (outcome.reason == FailureReason.SourceMissing) add(item.source)
            FileOutcome.Skipped -> Unit
        }
    }
}

/** Null unless files were put into the trash. */
internal fun restoreOf(work: FileWork, outcomes: List<FileOutcome>): FileWork? {
    if (work.kind != JobKind.Trash) return null
    val gone = work.items.zip(outcomes).mapNotNull { (item, outcome) ->
        (outcome as? FileOutcome.Done)?.let { FileItem(source = it.path, target = item.source) }
    }
    return if (gone.isEmpty()) null else FileWork(JobKind.Restore, gone)
}

/**
 * Like [changedPaths]. The new place in the trash is included, because MediaStore may have followed the file there
 * before Android 10.
 */
internal fun trashPaths(work: FileWork, outcomes: List<FileOutcome>): List<String> =
    work.items.zip(outcomes).flatMap { (item, outcome) ->
        when (work.kind) {
            JobKind.Trash -> when (outcome) {
                is FileOutcome.Done -> listOf(item.source, outcome.path)
                is FileOutcome.Failed ->
                    if (outcome.reason == FailureReason.SourceMissing) listOf(item.source) else emptyList()
                else -> emptyList()
            }
            JobKind.Restore -> when (outcome) {
                is FileOutcome.Done -> listOf(outcome.path)
                is FileOutcome.CopiedOnly -> listOf(outcome.path)
                else -> emptyList()
            }
            else -> emptyList()
        }
    }

/** Where [file] goes when it is restored, unless that name is taken. */
internal fun restoreItem(file: TrashedFile): FileItem {
    val root = file.path.substringBeforeLast("/$TRASH_FOLDER/")
    val folder = when (file.origin) {
        null -> "$root/Pictures"
        "" -> root
        else -> "$root/${file.origin}"
    }
    return FileItem(source = file.path, target = "$folder/${file.name}")
}

/** At the root of every volume. Matches `ops/trash.rs`. */
internal const val TRASH_FOLDER = ".zetilace-trash"
