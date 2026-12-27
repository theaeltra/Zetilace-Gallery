package com.zetilace.gallery.root

import android.content.Context
import android.util.Log
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import com.zetilace.gallery.data.FileJobs
import com.zetilace.gallery.data.SettingsStore
import com.zetilace.gallery.data.mediaVolumes
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** [isComplete] is false if some places could not be searched to the end. */
class LockedFolders(val folders: List<LockedFolder>, val isComplete: Boolean)

/**
 * Reads media in `Android/data`, which Android keeps from all apps. The only place that uses root, never before the
 * user has turned it on, and never to change a file there: root writes to nothing but files in the cache of this app.
 */
class RootFiles(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val jobs: FileJobs,
) {
    private val cache = File(context.cacheDir, "root")

    /** Guards everything below. The shell runs one command at a time anyway. */
    private val turn = Mutex()

    @Volatile
    private var shell: Shell? = null
    private var bases = emptyList<String>()

    /** What other apps and the viewer can open, with its id. */
    @Volatile
    private var shown: Pair<Long, File>? = null

    /** False once root was taken away or a command took too long. Only [folders] connects again. */
    val isConnected: Boolean get() = shell?.isAlive == true

    private val isOn: Boolean get() = settings.settings.value?.isRootOn == true

    /** Asks for root. Returns false if it was refused or does not exist. */
    suspend fun turnOn(): Boolean = withContext(Dispatchers.IO) {
        val isGranted = turn.withLock { connect() != null }
        if (isGranted) settings.change { it.copy(isRootOn = true) }
        isGranted
    }

    suspend fun turnOff() = withContext(Dispatchers.IO) {
        settings.change { it.copy(isRootOn = false) }
        turn.withLock { disconnect() }
    }

    /** Asks for root again if it has to. Null if root is off or was taken away, which turns it off. */
    suspend fun folders(): LockedFolders? = withRoot(mayAsk = true) { first ->
        var shell = first
        var isComplete = true
        bases = mediaVolumes(context).mapNotNull { volume ->
            lockedPlaces(volume.root).firstNotNullOfOrNull { place ->
                read(shell, "[ -d ${quoted(place)} ] && readlink -f -- ${quoted(place)}")
            }
        }.filter { it.endsWith(LOCKED_FOLDER) }.distinct()
        val folders = bases.flatMap { base ->
            // The last search took too long.
            if (!shell.isAlive) shell = connect() ?: return@flatMap emptyList()
            var list: File? = null
            try {
                list = newFile()
                // Fails if a single folder cannot be read, but lists the others.
                run(shell, "${findCommand(base)} > ${quoted(list.path)}", LIST_MS)
                if (!shell.isAlive) isComplete = false
                lockedFolders(list.readText(), base)
            } catch (e: IOException) {
                Log.w(TAG, "Could not list $base", e)
                isComplete = false
                emptyList()
            } finally {
                list?.delete()
            }
        }
        LockedFolders(folders, isComplete)
    }

    /** Copies [file] into the cache under its own name, without asking for root. Null if that is not possible. */
    suspend fun fetch(file: LockedFile): File? {
        val folder = File(cache, UUID.randomUUID().toString())
        try {
            return withRoot(mayAsk = false) { shell -> fetch(shell, file, folder) }
        } catch (e: CancellationException) {
            // Nobody gets to know about the copy.
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
            throw e
        }
    }

    private suspend fun fetch(shell: Shell, file: LockedFile, folder: File): File? {
        val path = read(shell, "readlink -f -- ${quoted(file.path)}")
        if (path == null || bases.none { isInside(path, it) }) return null
        val facts = read(shell, "stat -c '%s %Y' -- ${quoted(path)}")?.split(' ')
        val size = facts?.getOrNull(0)?.toLongOrNull() ?: return null
        val copy = File(folder, file.name)
        return try {
            // Exists before, so that it belongs to this app.
            if (!folder.mkdirs() || !copy.createNewFile() || size > cache.usableSpace - SPARE_BYTES) {
                throw IOException("No space")
            }
            run(shell, "cat -- ${quoted(path)} > ${quoted(copy.path)}", BASE_MS + size / BYTES_PER_MS)
            if (copy.length() != size) throw IOException("Incomplete")
            facts.getOrNull(1)?.toLongOrNull()?.let { copy.setLastModified(it * 1000) }
            copy
        } catch (e: IOException) {
            Log.w(TAG, "Could not read ${file.name}", e)
            folder.deleteRecursively()
            null
        }
    }

    /** Makes [file], which was fetched, available for [shownFile]. Returns its id. */
    fun show(file: File): Long {
        val id = System.currentTimeMillis()
        shown = id to file
        return id
    }

    fun shownFile(id: Long): File? = shown?.takeIf { it.first == id }?.second

    /** Removes what was made available with [show]. */
    fun hide() {
        val file = shown?.second ?: return
        shown = null
        scope.launch(Dispatchers.IO) { file.parentFile?.deleteRecursively() }
    }

    /** Removes fetched files, unless they are still being copied. */
    fun clean(): Job = scope.launch(Dispatchers.IO) {
        if (!jobs.isBusy) cache.deleteRecursively()
    }

    private suspend fun <T> withRoot(mayAsk: Boolean, block: suspend (Shell) -> T?): T? = withContext(Dispatchers.IO) {
        turn.withLock {
            if (!isOn || !mayAsk && !isConnected) return@withLock null
            val shell = connect()
            if (shell == null) {
                settings.change { it.copy(isRootOn = false) }
                return@withLock null
            }
            block(shell)
        }
    }

    /** A shell of its own, because the shared one of the library cannot be asked for again after a refusal. */
    private fun connect(): Shell? {
        shell?.let { if (it.isAlive) return it }
        disconnect()
        val new = try {
            Shell.Builder.create().setFlags(Shell.FLAG_MOUNT_MASTER).setTimeout(ASK_S).build()
        } catch (e: NoShellException) {
            Log.i(TAG, "No shell", e)
            return null
        }
        // Without root, the library falls back to a normal shell.
        if (new.isRoot) shell = new else close(new)
        return shell
    }

    private fun disconnect() {
        shell?.let(::close)
        shell = null
    }

    private fun close(shell: Shell) {
        try {
            shell.close()
        } catch (e: IOException) {
            Log.w(TAG, "Could not close the shell", e)
        }
    }

    /** Output of a [command] that succeeds, null otherwise. */
    private suspend fun read(shell: Shell, command: String): String? {
        val lines = ArrayList<String>()
        val isDone = run(shell, command, BASE_MS, lines)
        return if (isDone) lines.joinToString("\n").ifEmpty { null } else null
    }

    /** Not cancelled half-way, because the next command would have to wait for it anyway. */
    private suspend fun run(
        shell: Shell,
        command: String,
        limitMs: Long,
        lines: MutableList<String> = ArrayList(),
    ): Boolean = withContext(NonCancellable) {
        val result = withTimeoutOrNull(limitMs) {
            suspendCancellableCoroutine<Shell.Result> { waiting ->
                shell.newJob().add(command).to(lines).submit(Executor { it.run() }) { waiting.resume(it) }
            }
        }
        if (result == null) {
            Log.w(TAG, "A command takes too long")
            disconnect()
        }
        result?.isSuccess == true
    }

    private fun newFile(): File {
        cache.mkdirs()
        return File.createTempFile("file", null, cache)
    }

    private companion object {
        const val TAG = "RootFiles"
        const val LOCKED_FOLDER = "/Android/data"
        const val ASK_S = 60L
        const val BASE_MS = 20_000L
        const val LIST_MS = 90_000L
        const val BYTES_PER_MS = 1_000L
        const val SPARE_BYTES = 300L * 1024 * 1024
    }
}
