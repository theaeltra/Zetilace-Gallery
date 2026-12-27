package com.zetilace.gallery.data

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Tells MediaStore about changed files. What is about to change is written down first, so that MediaStore still hears
 * about it if the process dies in between.
 */
class ScanLog(private val context: Context, private val media: MediaRepository) {
    private val folder = File(context.filesDir, "scans")

    private val scanning = Mutex()

    /** Written by processes that died. Listed before this one writes anything. */
    private val interrupted by lazy { folder.listFiles().orEmpty().toList() }

    /** Blocking. Null if it could not be written, which is no reason to stop. */
    fun open(removed: List<String>, added: List<String>): File? {
        interrupted
        return try {
            folder.mkdirs()
            File.createTempFile("scan", null, folder).apply { writeBytes(encodeScan(ScanEntry(removed, added))) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write down the changes", e)
            null
        }
    }

    /** Nothing was changed. */
    fun discard(entry: File?) {
        entry?.delete()
    }

    /** [changed] are files that appeared, disappeared or were replaced. Can take minutes. */
    suspend fun finish(entry: File?, changed: Collection<String>) {
        scanning.withLock {
            withContext(Dispatchers.IO) {
                try {
                    rescan(context, changed)
                    entry?.delete()
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Could not update MediaStore", e)
                }
            }
        }
        withContext(Dispatchers.Main) { media.refresh() }
    }

    /** Finishes what processes that died have left. */
    suspend fun catchUp() {
        for (file in interrupted) {
            val changed = withContext(Dispatchers.IO) { if (file.exists()) changesIn(file) else null } ?: continue
            Log.i(TAG, "Catching up with ${changed.size} files")
            finish(file, changed)
        }
    }

    private fun changesIn(file: File): List<String> {
        val entry = try {
            decodeScan(file.readBytes())
        } catch (e: IOException) {
            Log.w(TAG, "Could not read the changes", e)
            return emptyList()
        }
        // Copies may have been given another name than the one that was wanted.
        val unknown = entry.added.mapNotNull { File(it).parentFile }.distinct().flatMap { parent ->
            val known = filesIn(context, parent.path).toHashSet()
            parent.listFiles().orEmpty().filter { !it.name.startsWith('.') && it.path !in known && it.isFile }
        }
        return entry.removed.filterNot { File(it).exists() } +
            entry.added.filter { File(it).exists() } +
            unknown.map { it.path }
    }

    private companion object {
        const val TAG = "ScanLog"
    }
}

internal data class ScanEntry(val removed: List<String>, val added: List<String>)

/** Every path has a sign in front and a zero, which no path contains, behind it. */
internal fun encodeScan(entry: ScanEntry): ByteArray = buildString {
    entry.removed.forEach { append('-').append(it).append('\u0000') }
    entry.added.forEach { append('+').append(it).append('\u0000') }
}.encodeToByteArray()

/** Leaves out a last path that was not written completely. */
internal fun decodeScan(data: ByteArray): ScanEntry {
    val paths = data.decodeToString().split('\u0000').dropLast(1)
    fun signed(sign: Char) = paths.filter { it.startsWith(sign) }.map { it.drop(1) }
    return ScanEntry(removed = signed('-'), added = signed('+'))
}
