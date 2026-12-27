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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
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

/** [items] of [count] are finished. [target] is the name of the folder, or null if files are moved back. */
data class RunningJob(
    val action: FileAction,
    val target: String?,
    val count: Int,
    val items: Int = 0,
    val bytes: Long = 0,
    val totalBytes: Long = 0,
    val isCancelling: Boolean = false,
)

data class JobSummary(
    val id: Long,
    val action: FileAction,
    /** Name of the folder, or null if the files were moved back. */
    val target: String?,
    val done: Int,
    val skipped: Int,
    /** Copied, but the originals could not be deleted. */
    val copiedOnly: Int,
    val failures: Map<FailureReason, Int>,
    /** Moves the files back. Null if that is not possible. */
    val undo: FileJob?,
)

/** Runs copies and moves one after another, for as long as the process lives. */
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

    private val pending = AtomicInteger()

    /** True until MediaStore knows about all changes. */
    val isBusy: Boolean get() = pending.get() > 0

    private val journal = File(context.filesDir, "journal")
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
                turn.withLock { recover() }
                scans.catchUp()
            }
        }
    }

    /**
     * Call while the app is visible, because the service cannot be started otherwise. [target] is the name of the
     * folder, or null to move files back.
     */
    fun start(job: FileJob, target: String?) {
        pending.incrementAndGet()
        val started = round.get()
        scope.launch(Dispatchers.IO) {
            try {
                val finished = turn.withLock { run(job, target, started) }
                // The next job does not have to wait for this.
                scans.finish(finished.scan, finished.changed)
                media.filesMoved(finished.moves)
            } finally {
                pending.decrementAndGet()
            }
        }
        FileJobService.start(context)
    }

    suspend fun check(job: FileJob): JobCheck = withContext(Dispatchers.IO) { FileOps.check(job) }

    /** Notes which files are in the way of the items at [conflicts], so that only these can be replaced. */
    suspend fun stamped(job: FileJob, conflicts: List<Int>): FileJob = withContext(Dispatchers.IO) {
        val items = job.items.toMutableList()
        for (at in conflicts) items[at] = items[at].copy(replaces = stampOf(items[at].target))
        job.copy(items = items)
    }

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
        summary.undo?.let { start(it, target = null) }
    }

    fun dismiss(id: Long) = _summaries.update { all -> all.filter { it.id != id } }

    /** What is left to do outside of [turn]. */
    private class Finished(val scan: File?, val changed: List<String>, val moves: List<FileMove>)

    private suspend fun run(wanted: FileJob, target: String?, started: Int): Finished {
        recover()
        // The jobs before this one may have changed the folder since the user was asked.
        val job = keepChanged(wanted, ::stampOf)
        val isMove = job.action == FileAction.Move
        // Asked before the job, because a card may be gone afterwards.
        val volumes = mediaVolumes(context)
        fun moves(paths: List<Pair<String, String>>) = paths.mapNotNull { (from, to) ->
            placeOf(from, volumes)?.let { old -> placeOf(to, volumes)?.let { new -> FileMove(from, old, new) } }
        }
        var scan: File? = null
        var expected = emptyList<Pair<String, String>>()
        val outcomes = if (started == round.get()) {
            scan = scans.open(
                removed = if (isMove) job.items.map { it.source } else emptyList(),
                added = job.items.map { it.target },
            )
            if (isMove) {
                expected = job.items.map { it.source to it.target }.filterNot { (_, to) -> File(to).exists() }
                media.filesMove(moves(expected))
            }
            execute(job, target, started).also { all ->
                // What could not be put back on a card may work now, instead of at the next job.
                if (all.any { it is FileOutcome.Failed }) recover()
            }
        } else {
            job.items.map { FileOutcome.Failed(FailureReason.Cancelled, "") }
        }
        outcomes.forEach {
            if (it is FileOutcome.Failed && it.reason != FailureReason.Cancelled) {
                Log.w(TAG, "${job.action} failed: ${it.reason} ${it.message}")
            }
        }
        val moved = moves(movedFiles(job, outcomes))
        val wrong = wrongFavorites(job, outcomes, expected.mapTo(HashSet()) { (_, to) -> to })
        media.filesForget(wrong.mapNotNull { placeOf(it, volumes) })
        media.filesMove(moved)
        val undo = if (target == null) null else undoOf(job, outcomes, volumes.map { it.root })
        _summaries.update { it + summaryOf(ids.incrementAndGet(), job.action, target, outcomes, undo) }
        return Finished(scan, changedPaths(job, outcomes), moved)
    }

    private suspend fun execute(job: FileJob, target: String?, started: Int): List<FileOutcome> = coroutineScope {
        val current = FileProgress()
        _running.value = RunningJob(job.action, target, job.items.size)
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
        try {
            FileOps.run(job, current, journal, cards)
        } catch (e: RuntimeException) {
            // Only thrown if the journal cannot be written, which is before any file is touched.
            Log.e(TAG, "Could not start", e)
            job.items.map { FileOutcome.Failed(FailureReason.Other, "") }
        } finally {
            updates.cancelAndJoin()
            synchronized(progressLock) { progress = null }
            current.close()
            _running.value = null
        }
    }

    /** Holds [turn]. Repeated before every job, because what is left on a removed card has to wait for its return. */
    private fun recover() {
        val restored = try {
            FileOps.recover(journal, mediaVolumes(context).map { it.root }, cards)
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

private fun summaryOf(id: Long, action: FileAction, target: String?, outcomes: List<FileOutcome>, undo: FileJob?) =
    JobSummary(
        id = id,
        action = action,
        target = target,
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

/**
 * Paths that may be marked because of another file: replaced ones, and those in [expected], which were marked before
 * the job, if the file did not get there.
 */
internal fun wrongFavorites(job: FileJob, outcomes: List<FileOutcome>, expected: Set<String>): List<String> =
    job.items.zip(outcomes).mapNotNull { (item, outcome) ->
        val isThere = outcome is FileOutcome.Done && outcome.path == item.target
        val isReplaced = isThere && item.conflict == ConflictChoice.Replace
        item.target.takeIf { isReplaced || (!isThere && it in expected) }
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
