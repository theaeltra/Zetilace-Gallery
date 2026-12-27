package com.zetilace.gallery.data

import android.content.ContentProviderOperation
import android.content.Context
import android.content.OperationApplicationException
import android.media.MediaScannerConnection
import android.os.Build
import android.os.RemoteException
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Tells MediaStore that files at [paths] were created, moved away or replaced, unless it ignores their volume. */
internal suspend fun rescan(context: Context, paths: Collection<String>) = withContext(Dispatchers.IO) {
    val roots = mediaVolumes(context).filter { it.isScanned }.map { it.root + "/" }
    val (trashed, visible) = paths.distinct()
        .filter { path -> roots.none { path.startsWith(it) } }
        .partition { "/$TRASH_FOLDER/" in it }
    val (present, gone) = visible.partition { File(it).exists() }
    // Before Android 11, scanning a missing file leaves its row behind.
    val scanned = if (Build.VERSION.SDK_INT < 30) {
        forget(context, gone + trashed)
        present
    } else {
        present + gone
    }
    for (batch in scanned.chunked(SCAN_BATCH)) {
        val isDone = withTimeoutOrNull(SCAN_BASE_MS + batch.size * SCAN_FILE_MS) { scan(context, batch) }
        if (isDone == null) Log.w(TAG, "Scanning ${batch.size} files takes too long")
    }
}

/** Everything MediaStore knows below [folder], at any depth. */
internal fun filesIn(context: Context, folder: String): List<String> {
    @Suppress("DEPRECATION")
    val data = MediaStore.MediaColumns.DATA
    val paths = ArrayList<String>()
    try {
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(data),
            "$data>=? AND $data<?",
            // '0' follows '/'.
            arrayOf("$folder/", folder + "0"),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val path = cursor.getString(0) ?: continue
                if (path.startsWith("$folder/", ignoreCase = true)) paths += path
            }
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not list files", e)
    }
    return paths
}

/** The files below [folder] that are really there. MediaStore does not know those that still wait for their scan. */
internal fun filesOnDisk(folder: String): List<String> {
    val root = File(folder)
    return root.walkTopDown()
        .onEnter { it == root || !it.name.startsWith('.') }
        .filter { !it.name.startsWith('.') && it.isFile }
        .map { it.path }
        .toList()
}

private suspend fun scan(context: Context, paths: List<String>) = suspendCancellableCoroutine { done ->
    val left = AtomicInteger(paths.size)
    MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
        if (left.decrementAndGet() == 0) done.resume(Unit)
    }
}

/** Deletes the rows only. `deletedata` keeps MediaStore from deleting a file that appears in the meantime. */
private fun forget(context: Context, paths: List<String>) {
    val files = MediaStore.Files.getContentUri("external").buildUpon()
        .appendQueryParameter("deletedata", "false")
        .build()
    for (batch in paths.chunked(FORGET_BATCH)) {
        val operations = batch.mapTo(ArrayList(batch.size)) { path ->
            ContentProviderOperation.newDelete(files)
                .withSelection("${MediaStore.MediaColumns.DATA}=?", arrayOf(path))
                .build()
        }
        try {
            context.contentResolver.applyBatch(MediaStore.AUTHORITY, operations)
        } catch (e: RemoteException) {
            Log.w(TAG, "Could not remove old rows", e)
        } catch (e: OperationApplicationException) {
            Log.w(TAG, "Could not remove old rows", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not remove old rows", e)
        }
    }
}

private const val TAG = "MediaRescan"
private const val SCAN_BATCH = 500
private const val SCAN_BASE_MS = 20_000L
private const val SCAN_FILE_MS = 200L
private const val FORGET_BATCH = 100
