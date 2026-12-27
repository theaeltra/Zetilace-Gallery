package com.zetilace.gallery.data

import android.content.Context
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.Immutable
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileOps
import com.zetilace.gallery.core.FileOutcome
import com.zetilace.gallery.core.FolderRef
import java.io.File
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** A folder on the device. [path] is absolute. */
@Immutable
data class AlbumEntry(val folder: FolderRef, val name: String, val path: String, val count: Int, val cover: MediaThumb?)

/** A mounted volume. [freeBytes] is null if unknown. */
@Immutable
data class Storage(
    val volume: String,
    val root: String,
    val label: String,
    val freeBytes: Long?,
    val albums: List<AlbumEntry>,
)

@Immutable
data class AlbumsContent(val storages: List<Storage>, val recent: List<AlbumEntry>) {
    val albums: Sequence<AlbumEntry> get() = storages.asSequence().flatMap { it.albums }
}

class AlbumRepository(
    private val context: Context,
    private val media: MediaRepository,
    private val folders: FolderStore,
) {
    /** Changes when folders were created, renamed or used. */
    val changes: StateFlow<Int> = folders.changes

    suspend fun load(): AlbumsContent = withContext(Dispatchers.IO) {
        val list = media.albums()
        val withMedia = list.albums.withIndex().groupBy { (_, album) -> album.folder.volume }
        val created = folders.created().groupBy { it.volume }
        val storages = mediaVolumes(context).map { volume ->
            val label = volumeLabel(context, volume.root)
            fun entry(folder: FolderRef, count: Int, cover: MediaThumb?) =
                AlbumEntry(folder, folder.name.ifEmpty { label }, volume.path(folder), count, cover)

            val entries = withMedia[volume.name].orEmpty().map { (at, album) ->
                val cover = list.covers.run {
                    MediaThumb(volume.name, id(at), kind(at), modifiedS(at), quarterTurns(at), ThumbSize.Large)
                }
                entry(album.folder, album.count, cover)
            }
            val known = entries.mapTo(HashSet()) { it.folder }
            val empty = created[volume.name].orEmpty()
                .filter { it !in known && File(volume.path(it)).isDirectory }
                .map { entry(it, 0, null) }
            Storage(
                volume = volume.name,
                root = volume.root,
                label = label,
                freeBytes = FileOps.freeSpace(volume.root),
                albums = (entries + empty).sortedWith(albumOrder()),
            )
        }
        val entries = storages.flatMap { it.albums }.associateBy { it.folder }
        AlbumsContent(storages, folders.recent().mapNotNull(entries::get))
    }

    /** Creates a folder in Pictures. */
    suspend fun create(storage: Storage, name: String): FileOutcome = withContext(Dispatchers.IO) {
        val parent = File(storage.root, PICTURES)
        if (!parent.isDirectory) FileOps.createFolder(storage.root, PICTURES)
        val outcome = FileOps.createFolder(parent.path, name)
        if (outcome is FileOutcome.Done) folders.addCreated(folderAt(storage.volume, storage.root, outcome.path))
        outcome
    }

    suspend fun rename(folder: FolderRef, name: String): FileOutcome = withContext(Dispatchers.IO) {
        val volume = mediaVolumes(context).find { it.name == folder.volume }
            ?: return@withContext FileOutcome.Failed(FailureReason.StorageGone, "")
        val old = volume.path(folder)
        val files = filesIn(old)
        val outcome = FileOps.renameFolder(old, name)
        if (outcome is FileOutcome.Done) {
            withContext(NonCancellable) {
                folders.rename(folder, folderAt(volume.name, volume.root, outcome.path))
                rescan(context, files + files.map { outcome.path + it.substring(old.length) })
                withContext(Dispatchers.Main) { media.refresh() }
            }
        }
        outcome
    }

    /** Remembers [folder] as a target. */
    suspend fun use(folder: FolderRef) = withContext(Dispatchers.IO) { folders.use(folder) }

    /** Everything MediaStore knows below [folder], at any depth. */
    private fun filesIn(folder: String): List<String> {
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

    private companion object {
        const val TAG = "AlbumRepository"
        const val PICTURES = "Pictures"
    }
}

internal fun folderAt(volume: String, root: String, path: String) = FolderRef(volume, path.removePrefix("$root/"))

/** Apps and the system expect the folders at the top, such as DCIM, to stay where they are. */
internal fun canRename(folder: FolderRef): Boolean =
    folder.path.isNotEmpty() && folder.path !in STANDARD_FOLDERS

private fun MediaVolume.path(folder: FolderRef) = if (folder.path.isEmpty()) root else "$root/${folder.path}"

/** The camera first, then by name. */
private fun albumOrder(): Comparator<AlbumEntry> =
    compareBy<AlbumEntry> { it.folder.path != CAMERA }.thenBy(Collator.getInstance()) { it.name }.thenBy { it.path }

private const val CAMERA = "DCIM/Camera"
private val STANDARD_FOLDERS = setOf(
    "Alarms", "Android", "Audiobooks", "DCIM", CAMERA, "Documents", "Download", "Movies", "Music", "Notifications",
    "Pictures", "Podcasts", "Recordings", "Ringtones",
)
