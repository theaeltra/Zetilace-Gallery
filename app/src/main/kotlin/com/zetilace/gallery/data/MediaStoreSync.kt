package com.zetilace.gallery.data

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.util.Log
import androidx.annotation.RequiresApi
import com.zetilace.gallery.core.LibrarySync
import com.zetilace.gallery.core.MediaBatch
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.core.MediaLibrary
import com.zetilace.gallery.core.MediaRecord

/** Brings the library in line with MediaStore. Blocking and not thread-safe. */
internal class MediaStoreSync(private val context: Context, private val library: MediaLibrary) {
    /** Before Android 11 there are no generations, so each process starts with a full scan. */
    private val scanned = mutableSetOf<MediaVolume>()

    /** When to search the volumes that MediaStore does not know again. */
    private val nextSearch = mutableMapOf<MediaVolume, Long>()

    /** Adds the newest items to an empty library so that there is something to show early. */
    fun addNewest() {
        library.sync().use { sync ->
            for (volume in mediaVolumes(context).filter { !it.isScanned }) {
                val index = sync.volume(volume.name, volume.root)
                keepOnFailure(volume) {
                    query(volume, DETAILS, limit = NEWEST) { addAll(it, sync, index, volume) }
                }
            }
            sync.commit(dropMissing = false)
        }
    }

    /**
     * Returns false if some volumes could not be read. Their items stay as they were. Volumes that MediaStore does not
     * know are searched at most every few seconds, unless [isFull] is set.
     */
    fun run(access: MediaAccess, isFull: Boolean): Boolean {
        var complete = true
        val volumes = mediaVolumes(context)
        // Storage is not ready yet, for example right after a restart.
        if (volumes.isEmpty()) return false
        nextSearch.keys.retainAll(volumes.toSet())
        library.sync().use { sync ->
            for (volume in volumes) {
                val index = sync.volume(volume.name, volume.root)
                complete = complete and keepOnFailure(volume) {
                    when {
                        volume.isScanned -> search(sync, index, volume, isFull)
                        Build.VERSION.SDK_INT >= 30 -> scanByGeneration(sync, index, volume, access)
                        else -> scanByStamp(sync, index, volume)
                    }
                }
            }
            // Permission may have been withdrawn during the scan, which looks like deleted media.
            if (currentMediaAccess(context) != access) return false
            sync.commit(dropMissing = true)
        }
        return complete
    }

    private fun search(sync: LibrarySync, index: Int, volume: MediaVolume, isFull: Boolean) {
        val start = SystemClock.elapsedRealtime()
        if (!isFull && start < nextSearch.getOrDefault(volume, 0)) return
        sync.scan(index)
        sync.finishAll(index, BY_SEARCH, 0)
        val end = SystemClock.elapsedRealtime()
        nextSearch[volume] = end + maxOf((end - start) * 10, SEARCH_PAUSE_MS)
    }

    @RequiresApi(30)
    private fun scanByGeneration(sync: LibrarySync, index: Int, volume: MediaVolume, access: MediaAccess) {
        // Read before the query, so that changes made meanwhile are found by the next sync.
        val generation = MediaStore.getGeneration(context, volume.name)
        val store = checkNotNull(MediaStore.getVersion(context, volume.name)) { "Volume is gone" }
        // The user can pick other items without MediaStore changing, so never skip that scan.
        val version = if (access == MediaAccess.Partial) "" else "$store|$access"
        val known = library.volumeGeneration(volume.name, version)
        when {
            known == generation -> return
            known in 0..<generation -> {
                query(volume, DETAILS, "${FileColumns.GENERATION_MODIFIED} > $known") {
                    addAll(it, sync, index, volume)
                }
                val ids = ids(volume)
                // An earlier scan can have skipped items that moved while it was reading.
                addByIds(library.missingIds(volume.name, ids), sync, index, volume)
                sync.finishChanges(index, ids, known, version, generation)
            }
            else -> {
                query(volume, DETAILS) { addAll(it, sync, index, volume) }
                sync.finishAll(index, version, generation)
            }
        }
    }

    private fun scanByStamp(sync: LibrarySync, index: Int, volume: MediaVolume) {
        val isKnown = library.volumeGeneration(volume.name, BY_STAMP) >= 0
        if (volume !in scanned || !isKnown) {
            query(volume, DETAILS) { addAll(it, sync, index, volume) }
            sync.finishAll(index, BY_STAMP, 0)
            scanned += volume
            return
        }
        val stamps = query(volume, STAMPS, read = ::readStamps)
        addByIds(library.staleIds(volume.name, stamps), sync, index, volume)
        val ids = LongArray(stamps.size / STAMP_LEN) { stamps[it * STAMP_LEN] }
        sync.finishChanges(index, ids, since = 0, version = BY_STAMP, generation = 0)
    }

    private fun addByIds(ids: LongArray, sync: LibrarySync, index: Int, volume: MediaVolume) {
        for (some in ids.asList().chunked(IDS_PER_QUERY)) {
            query(volume, DETAILS, "${FileColumns._ID} IN (${some.joinToString(",")})") {
                addAll(it, sync, index, volume)
            }
        }
    }

    private fun ids(volume: MediaVolume): LongArray =
        query(volume, arrayOf(FileColumns._ID)) { cursor ->
            val ids = LongArray(cursor.count)
            var at = 0
            while (at < ids.size && cursor.moveToNext()) ids[at++] = cursor.getLong(0)
            check(at == ids.size) { INCOMPLETE }
            ids
        }

    private fun readStamps(cursor: Cursor): LongArray {
        val stamps = LongArray(cursor.count * STAMP_LEN)
        var at = 0
        while (at < stamps.size && cursor.moveToNext()) {
            for (column in 0..2) stamps[at++] = cursor.getLong(column)
            stamps[at++] = cursor.getString(3).orEmpty().hashCode().toLong()
        }
        check(at == stamps.size) { INCOMPLETE }
        return stamps
    }

    private fun addAll(cursor: Cursor, sync: LibrarySync, index: Int, volume: MediaVolume) {
        val prefix = volume.root + "/"
        val record = MediaRecord()
        while (cursor.moveToNext()) {
            val path = cursor.getString(DATA) ?: continue
            if (!path.startsWith(prefix)) continue
            record.id = cursor.getLong(ID)
            record.path = path.substring(prefix.length)
            record.kind = when {
                cursor.getInt(TYPE) == FileColumns.MEDIA_TYPE_VIDEO -> MediaKind.Video
                cursor.getString(MIME) == "image/gif" -> MediaKind.Animation
                else -> MediaKind.Photo
            }
            record.takenMs = if (cursor.isNull(TAKEN)) MediaBatch.NO_DATE else cursor.getLong(TAKEN)
            record.modifiedS = cursor.getLong(MODIFIED)
            record.size = cursor.getLong(SIZE).coerceAtLeast(0)
            record.durationMs = cursor.getLong(DURATION).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            record.width = cursor.getInt(WIDTH).coerceAtLeast(0)
            record.height = cursor.getInt(HEIGHT).coerceAtLeast(0)
            record.quarterTurns = (cursor.getInt(ORIENTATION) / 90).mod(4)
            sync.add(index, record)
        }
        // Moving also fails when MediaStore cannot deliver the next part of a long list.
        check(cursor.isAfterLast) { INCOMPLETE }
    }

    private fun <T> query(
        volume: MediaVolume,
        columns: Array<String>,
        where: String? = null,
        limit: Int? = null,
        read: (Cursor) -> T,
    ): T {
        // On some versions, MediaStore follows files into the trash of the app.
        val conditions = mutableListOf(IS_MEDIA, "${FileColumns.DATA} NOT LIKE '%/$TRASH_FOLDER/%'")
        var args: Array<String>? = null
        if (Build.VERSION.SDK_INT >= 29) conditions += "${FileColumns.IS_PENDING} = 0"
        if (Build.VERSION.SDK_INT >= 30) conditions += "${FileColumns.IS_TRASHED} = 0"
        if (Build.VERSION.SDK_INT < 29) {
            // There is only one MediaStore volume for all storage.
            conditions += "${FileColumns.DATA} LIKE ?"
            args = arrayOf("${volume.root}/%")
        }
        if (where != null) conditions += where
        val selection = conditions.joinToString(" AND ")
        val uri = MediaStore.Files.getContentUri(if (Build.VERSION.SDK_INT >= 29) volume.name else "external")
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            queryWithLimit(uri, columns, selection, limit)
        } else {
            val order = limit?.let { "$NEWEST_FIRST LIMIT $it" }
            context.contentResolver.query(uri, columns, selection, args, order)
        }
        return checkNotNull(cursor) { "MediaStore did not answer" }.use(read)
    }

    @RequiresApi(30)
    private fun queryWithLimit(uri: Uri, columns: Array<String>, selection: String, limit: Int?): Cursor? {
        val options = Bundle()
        options.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
        if (limit != null) {
            options.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, NEWEST_FIRST)
            options.putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        return context.contentResolver.query(uri, columns, options, null)
    }

    /** A volume can be removed at any time. Its items stay until a scan succeeds. */
    private inline fun keepOnFailure(volume: MediaVolume, scan: () -> Unit): Boolean {
        try {
            scan()
            return true
        } catch (e: RuntimeException) {
            Log.w("MediaStoreSync", "Could not scan ${volume.name}", e)
            return false
        }
    }

    private companion object {
        const val INCOMPLETE = "MediaStore returned only a part"

        /** Version of volumes that are compared item by item, before Android 11. */
        const val BY_STAMP = "stamps"

        /** Version of volumes that MediaStore does not know. */
        const val BY_SEARCH = "files"
        const val SEARCH_PAUSE_MS = 5000L
        const val NEWEST = 500
        const val IDS_PER_QUERY = 500
        const val NEWEST_FIRST = "${FileColumns.DATE_MODIFIED} DESC"
        const val IS_MEDIA = "(${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_IMAGE}" +
            " OR ${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_VIDEO})"

        const val STAMP_LEN = 4
        val STAMPS = arrayOf(
            FileColumns._ID,
            FileColumns.DATE_MODIFIED,
            FileColumns.SIZE,
            FileColumns.DATA,
        )

        @Suppress("DEPRECATION")
        val DETAILS = arrayOf(
            FileColumns._ID,
            FileColumns.DATA,
            FileColumns.MEDIA_TYPE,
            FileColumns.MIME_TYPE,
            FileColumns.DATE_TAKEN,
            FileColumns.DATE_MODIFIED,
            FileColumns.SIZE,
            FileColumns.DURATION,
            FileColumns.WIDTH,
            FileColumns.HEIGHT,
            FileColumns.ORIENTATION,
        )
        const val ID = 0
        const val DATA = 1
        const val TYPE = 2
        const val MIME = 3
        const val TAKEN = 4
        const val MODIFIED = 5
        const val SIZE = 6
        const val DURATION = 7
        const val WIDTH = 8
        const val HEIGHT = 9
        const val ORIENTATION = 10
    }
}
