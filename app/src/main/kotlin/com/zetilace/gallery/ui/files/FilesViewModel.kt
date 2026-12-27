package com.zetilace.gallery.ui.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.core.ConflictChoice
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.FileItem
import com.zetilace.gallery.core.FileJob
import com.zetilace.gallery.core.JobCheck
import com.zetilace.gallery.core.TrashedFile
import com.zetilace.gallery.data.AlbumEntry
import com.zetilace.gallery.data.AlbumRepository
import com.zetilace.gallery.data.CardAccess
import com.zetilace.gallery.data.FileJobs
import com.zetilace.gallery.data.FileWork
import com.zetilace.gallery.data.JobKind
import com.zetilace.gallery.data.JobSummary
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.restoreItem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the user is asked before files are copied or moved. */
sealed interface FilesStep {
    /** [media] holds item ids by volume, [files] paths of files that are not in the library. */
    data class Pick(
        val action: FileAction,
        val media: Map<String, LongArray>,
        val isWorking: Boolean = false,
        val files: List<String> = emptyList(),
    ) : FilesStep {
        val count: Int = media.values.sumOf { it.size } + files.size
    }

    /** Names that are taken in [target], one after another. [conflicts] are positions in [job]. */
    data class Conflicts(
        val job: FileJob,
        val target: AlbumEntry,
        val conflicts: List<Int>,
        val at: Int = 0,
    ) : FilesStep {
        val name: String get() = job.items[conflicts[at]].target.substringAfterLast('/')
        val left: Int get() = conflicts.size - at
    }

    /** Nothing was changed. */
    sealed interface Problem : FilesStep
    data class AlreadyThere(val folder: String) : Problem
    data class NoSpace(val storage: String, val missingBytes: Long) : Problem
    data class Impossible(val reason: FailureReason) : Problem
}

class FilesViewModel(
    private val media: MediaRepository,
    private val jobs: FileJobs,
    private val albums: AlbumRepository,
    val cardAccess: CardAccess,
) : ViewModel() {
    val running = jobs.running
    val summaries = jobs.summaries

    var step by mutableStateOf<FilesStep?>(null)
        private set

    /** How many jobs were started here. */
    var started by mutableIntStateOf(0)
        private set

    private var preparation: Job? = null

    /** Asks where to put [media], which holds item ids by volume. */
    fun pick(action: FileAction, media: Map<String, LongArray>) {
        dismiss()
        step = FilesStep.Pick(action, media)
    }

    /** Asks where to copy [files], which are readable but not in the library. */
    fun pickFiles(files: List<String>) {
        dismiss()
        step = FilesStep.Pick(FileAction.Copy, emptyMap(), files = files)
    }

    /** [storage] is the name of the storage that [target] is on. */
    fun choose(target: AlbumEntry, storage: String) {
        val pick = step as? FilesStep.Pick ?: return
        if (pick.isWorking) return
        step = pick.copy(isWorking = true)
        preparation = viewModelScope.launch {
            val paths = pick.files.ifEmpty { media.paths(pick.media) }
            val items = withContext(Dispatchers.Default) { itemsFor(paths, target.path) }
            if (items.isEmpty()) {
                step = if (paths.isEmpty()) {
                    FilesStep.Impossible(FailureReason.SourceMissing)
                } else {
                    FilesStep.AlreadyThere(target.name)
                }
                return@launch
            }
            val changed = items.map { it.source }.takeIf { pick.action == FileAction.Move }.orEmpty() + target.path
            if (!cardAccess.ensure(changed)) {
                step = pick
                return@launch
            }
            val job = FileJob(pick.action, items)
            when (val check = jobs.check(job)) {
                is JobCheck.Impossible -> step = FilesStep.Impossible(check.reason)
                is JobCheck.Ready -> when {
                    check.neededBytes > check.freeBytes ->
                        step = FilesStep.NoSpace(storage, check.neededBytes - check.freeBytes)
                    check.conflicts.isNotEmpty() ->
                        step = FilesStep.Conflicts(jobs.stamped(job, check.conflicts), target, check.conflicts)
                    else -> start(job, target)
                }
            }
        }
    }

    /** Settles the conflict [at], or all from there on. Does nothing if it is settled already. */
    fun resolve(at: Int, choice: ConflictChoice, forAll: Boolean) {
        val step = step as? FilesStep.Conflicts ?: return
        if (at != step.at) return
        val next = step.resolved(choice, forAll)
        if (next.left == 0) start(next.job, next.target) else this.step = next
    }

    /** Puts items into the trash, where they can be restored. [ids] holds item ids by volume. */
    fun trash(ids: Map<String, LongArray>) {
        dismiss()
        preparation = viewModelScope.launch {
            val paths = media.paths(ids)
            if (paths.isEmpty()) {
                step = FilesStep.Impossible(FailureReason.SourceMissing)
            } else {
                change(FileWork(JobKind.Trash, paths.map { FileItem(source = it, target = "") }))
            }
        }
    }

    fun restore(files: List<TrashedFile>) {
        dismiss()
        preparation = viewModelScope.launch { change(FileWork(JobKind.Restore, files.map(::restoreItem))) }
    }

    /** Deletes files in the trash for good, so ask before. */
    fun delete(files: List<TrashedFile>) {
        dismiss()
        preparation = viewModelScope.launch {
            change(FileWork(JobKind.Delete, files.map(::restoreItem)))
        }
    }

    /** Puts [file], which this app has written, at [target]. Returns true once it is there. */
    suspend fun keep(file: String, target: String): Boolean {
        val isDone = jobs.start(FileWork(JobKind.Copy, listOf(FileItem(file, target)), File(target).parentFile?.name))
        started++
        return isDone.await()
    }

    private suspend fun change(work: FileWork) {
        if (work.items.isEmpty() || !cardAccess.ensure(work.items.map { it.source })) return
        jobs.start(work)
        started++
    }

    fun dismiss() {
        preparation?.cancel()
        step = null
    }

    fun cancelJob() = jobs.cancel()

    fun undo(summary: JobSummary) = jobs.undo(summary)

    fun dismissSummary(id: Long) = jobs.dismiss(id)

    private fun start(job: FileJob, target: AlbumEntry) {
        val kind = if (job.action == FileAction.Copy) JobKind.Copy else JobKind.Move
        jobs.start(FileWork(kind, job.items, target.name))
        viewModelScope.launch { albums.use(target.folder) }
        started++
        step = null
    }
}

/** Leaves out files that are in [folder] already. */
internal fun itemsFor(paths: List<String>, folder: String): List<FileItem> = paths.mapNotNull { path ->
    val file = File(path)
    if (file.parent == folder) null else FileItem(source = path, target = "$folder/${file.name}")
}

internal fun FilesStep.Conflicts.resolved(choice: ConflictChoice, forAll: Boolean): FilesStep.Conflicts {
    val end = if (forAll) conflicts.size else at + 1
    val items = job.items.toMutableList()
    for (item in conflicts.subList(at, end)) items[item] = items[item].copy(conflict = choice)
    return copy(job = job.copy(items = items), at = end)
}
