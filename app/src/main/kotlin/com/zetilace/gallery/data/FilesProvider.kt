package com.zetilace.gallery.data

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore.MediaColumns
import android.webkit.MimeTypeMap
import com.zetilace.gallery.BuildConfig
import com.zetilace.gallery.GalleryApp
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Read access to library items on volumes that MediaStore does not know, and to the locked file that is shown. */
class FilesProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Files can only be read")
        val file = file(uri) ?: throw FileNotFoundException("Unknown item")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? {
        val extension = file(uri)?.extension?.lowercase() ?: return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }

    @Suppress("DEPRECATION")
    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val columns = projection ?: COLUMNS
        val cursor = MatrixCursor(columns)
        val file = file(uri)?.takeIf { it.exists() } ?: return cursor
        val values = columns.map { column ->
            when (column) {
                MediaColumns.DISPLAY_NAME -> file.name
                // The copy of a locked file is not where the file belongs.
                MediaColumns.DATA -> file.path.takeIf { uri.pathSegments.firstOrNull() != LOCKED }
                MediaColumns.SIZE -> file.length()
                MediaColumns.DATE_MODIFIED -> file.lastModified() / 1000
                else -> null
            }
        }
        cursor.addRow(values)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int = 0

    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = 0

    /** Only files in the library, so that no other path can be opened. */
    private fun file(uri: Uri): File? {
        val (volume, id) = uri.pathSegments.takeIf { it.size == 2 } ?: return null
        val ids = longArrayOf(id.toLongOrNull() ?: return null)
        val container = (context?.applicationContext as GalleryApp).container
        if (volume == LOCKED) return container.root.shownFile(ids[0])
        val media = container.media
        // The library is only read once the app was opened, but another app can ask before that.
        val paths = runBlocking { withTimeoutOrNull(WAIT_MS) { media.paths(mapOf(volume to ids)) } }
        return paths?.firstOrNull()?.let(::File)
    }

    companion object {
        private const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.files"
        private const val WAIT_MS = 3000L

        /** Not the name of a volume, as those of scanned ones have a prefix. */
        private const val LOCKED = "locked"

        @Suppress("DEPRECATION")
        private val COLUMNS =
            arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.DATA, MediaColumns.SIZE, MediaColumns.DATE_MODIFIED)

        internal fun lockedUri(id: Long): Uri = uri(LOCKED, id)

        internal fun uri(volume: String, id: Long): Uri = ContentUris.withAppendedId(
            Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(volume).build(),
            id,
        )
    }
}
