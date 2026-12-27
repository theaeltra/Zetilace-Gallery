package com.zetilace.gallery.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.core.MediaLibrary
import com.zetilace.gallery.core.MediaRecord
import java.io.File

/**
 * Repeats the media on the device until there are [COUNT] items, to test large libraries. Turned
 * on by creating `files/test-items` in the data folder of the app. No media files are written.
 */
internal object TestData {
    private const val COUNT = 50_000
    private const val STEP_MS = 40 * 60 * 1000L
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    fun isOn(context: Context): Boolean = File(context.filesDir, "test-items").exists()

    /**
     * Stands in for a USB drive, which MediaStore does not know: `UsbTest` in the shared storage, if
     * `files/test-storage` exists.
     */
    fun volumes(context: Context): List<File> {
        if (!File(context.filesDir, "test-storage").exists()) return emptyList()
        @Suppress("DEPRECATION")
        return listOf(File(Environment.getExternalStorageDirectory(), "UsbTest"))
    }

    fun fill(context: Context, library: MediaLibrary) {
        val volume = mediaVolumes(context).first()
        val originals = originals(context, volume)
        if (originals.isEmpty()) return
        // The same dates after a restart.
        val now = System.currentTimeMillis() / DAY_MS * DAY_MS
        library.sync().use { sync ->
            val index = sync.volume(volume.name, volume.root)
            val record = MediaRecord()
            for (n in 0 until COUNT) {
                val original = originals[n % originals.size]
                record.id = original.id or (n.toLong() shl 32)
                record.kind = original.kind
                record.durationMs = original.durationMs
                record.takenMs = now - n * STEP_MS
                record.modifiedS = record.takenMs / 1000
                record.path = "DCIM/Test/IMG_$n.jpg"
                sync.add(index, record)
            }
            sync.finishAll(index, "test", 0)
            sync.commit(dropMissing = true)
        }
    }

    /** The MediaStore id behind an id made by [fill]. */
    fun storeId(id: Long): Long = id and 0xFFFFFFFFL

    private class Original(val id: Long, val kind: MediaKind, val durationMs: Int)

    private fun originals(context: Context, volume: MediaVolume): List<Original> {
        val cursor = context.contentResolver.query(
            MediaStore.Files.getContentUri(if (Build.VERSION.SDK_INT >= 29) volume.name else "external"),
            arrayOf(FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.DURATION),
            "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})",
            null,
            "${FileColumns._ID} DESC",
        )
        return checkNotNull(cursor).use {
            buildList {
                while (it.moveToNext()) {
                    val isVideo = it.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO
                    val kind = when {
                        isVideo -> MediaKind.Video
                        // Only for its badge.
                        size % 5 == 4 -> MediaKind.Animation
                        else -> MediaKind.Photo
                    }
                    add(Original(it.getLong(0), kind, it.getInt(2)))
                }
            }
        }
    }
}
