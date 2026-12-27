package com.zetilace.gallery.data

import android.content.Context
import androidx.compose.runtime.Immutable
import com.zetilace.gallery.core.CardFiles
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileOps
import com.zetilace.gallery.core.FileOutcome
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.core.FolderStep
import com.zetilace.gallery.core.LibraryQuery
import com.zetilace.gallery.core.MediaFilter
import java.io.File
import java.text.Collator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Stands for the favorites of all folders where the folder of an album is expected. No volume has this name. */
val FAVORITES = FolderRef("favorites:", "")

/** A folder on the device. [path] is absolute. */
@Immutable
data class AlbumEntry(
    val folder: FolderRef,
    val name: String,
    val path: String,
    val count: Int,
    val cover: MediaThumb?,
    val isPinned: Boolean = false,
    /** Listed apart from the other albums, and its media is not part of the library. */
    val isHidden: Boolean = false,
)

/** A mounted volume. [freeBytes] is null if unknown. */
@Immutable
data class Storage(
    val volume: String,
    val root: String,
    val label: String,
    val freeBytes: Long?,
    val albums: List<AlbumEntry>,
)

/** [favorites] has neither a name nor a path. */
@Immutable
data class AlbumsContent(val storages: List<Storage>, val recent: List<AlbumEntry>, val favorites: AlbumEntry) {
    val albums: Sequence<AlbumEntry> get() = storages.asSequence().flatMap { it.albums }
}

class AlbumRepository internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val media: MediaRepository,
    private val folders: FolderStore,
    private val scans: ScanLog,
    private val cards: CardFiles,
    private val cardAccess: CardAccess,
) {
    /** Changes when folders were created, renamed or used. */
    val changes: StateFlow<Int> = folders.changes

    suspend fun load(order: AlbumOrder): AlbumsContent = withContext(Dispatchers.IO) {
        val list = media.albums()
        val marks = media.folderMarks()
        val withMedia = list.albums.withIndex().groupBy { (_, album) -> album.folder.volume }
        val created = folders.created().groupBy { it.volume }
        val storages = mediaVolumes(context).map { volume ->
            val label = volumeLabel(context, volume.root)
            fun entry(folder: FolderRef, count: Int, cover: MediaThumb?) =
                AlbumEntry(
                    folder = folder,
                    name = folder.name.ifEmpty { label },
                    path = volume.path(folder),
                    count = count,
                    cover = cover,
                    isPinned = folder in marks.pinned,
                    isHidden = folder in marks.hidden,
                )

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
                albums = (entries + empty).sortedWith(albumOrder(order, marks.pinned)),
            )
        }
        val entries = storages.flatMap { it.albums }.associateBy { it.folder }
        AlbumsContent(storages, folders.recent().mapNotNull(entries::get), favorites())
    }

    private suspend fun favorites(): AlbumEntry = media.read(LibraryQuery(filter = MediaFilter.Favorites)) { view ->
        val cover = view.items.run {
            if (size == 0) return@run null
            MediaThumb(view.volumes[volume(0)], id(0), kind(0), modifiedS(0), quarterTurns(0), ThumbSize.Large)
        }
        AlbumEntry(FAVORITES, name = "", path = "", count = view.items.size, cover = cover)
    }

    /** Creates a folder in Pictures. */
    suspend fun create(storage: Storage, name: String): FileOutcome = withContext(Dispatchers.IO) {
        if (!cardAccess.ensure(listOf(storage.root))) return@withContext notAllowed()
        val parent = File(storage.root, PICTURES)
        if (!parent.isDirectory) FileOps.createFolder(storage.root, PICTURES, cards)
        val outcome = FileOps.createFolder(parent.path, name, cards)
        if (outcome is FileOutcome.Done) folders.addCreated(folderAt(storage.volume, storage.root, outcome.path))
        outcome
    }

    suspend fun rename(folder: FolderRef, name: String): FileOutcome = withContext(Dispatchers.IO) {
        val volume = mediaVolumes(context).find { it.name == folder.volume }
            ?: return@withContext FileOutcome.Failed(FailureReason.StorageGone, "")
        if (!cardAccess.ensure(listOf(volume.root))) return@withContext notAllowed()
        val old = volume.path(folder)
        val files = (filesIn(context, old) + filesOnDisk(old)).distinct()
        val new = File(old).resolveSibling(name).path
        val moved = files.map { new + it.substring(old.length) }
        val renamed = folderAt(volume.name, volume.root, new)
        // Goes on without the screen that asked for it, which only waits long enough to show most folders complete.
        val (outcome, update) = withContext<Pair<FileOutcome, Job?>>(NonCancellable) {
            val scan = scans.open(removed = files, added = moved)
            val isMarked = !File(new).exists() && media.folderMove(FolderStep.Before, folder, renamed)
            val outcome = FileOps.renameFolder(old, name, cards)
            if (outcome !is FileOutcome.Done) {
                scans.discard(scan)
                if (isMarked) media.folderMove(FolderStep.Failed, folder, renamed)
                return@withContext outcome to null
            }
            if (!isMarked) media.folderMove(FolderStep.Before, folder, renamed)
            folders.rename(folder, renamed)
            outcome to scope.launch {
                scans.finish(scan, files + moved)
                media.folderMoved(old, folder, renamed)
            }
        }
        if (update != null) withTimeoutOrNull(RENAME_WAIT_MS) { update.join() }
        outcome
    }

    /** Remembers [folder] as a target. */
    suspend fun use(folder: FolderRef) = withContext(Dispatchers.IO) { folders.use(folder) }

    private fun notAllowed() = FileOutcome.Failed(FailureReason.NotWritable, "")

    private companion object {
        const val RENAME_WAIT_MS = 5_000L
        const val PICTURES = "Pictures"
    }
}

internal fun folderAt(volume: String, root: String, path: String) = FolderRef(volume, path.removePrefix("$root/"))

/** Apps and the system expect the folders at the top, such as DCIM, to stay where they are. */
internal fun canRename(folder: FolderRef): Boolean =
    folder.path.isNotEmpty() && folder.path !in STANDARD_FOLDERS

private fun MediaVolume.path(folder: FolderRef) = if (folder.path.isEmpty()) root else "$root/${folder.path}"

/** Pinned folders first, then the camera if sorted by name. */
internal fun albumOrder(order: AlbumOrder, pinned: List<FolderRef>): Comparator<AlbumEntry> {
    val places = pinned.withIndex().associate { (at, folder) -> folder to at }
    val first = compareBy<AlbumEntry> { places[it.folder] ?: Int.MAX_VALUE }
    val chosen = when (order) {
        AlbumOrder.Name -> first.thenBy { it.folder.path != CAMERA }
        AlbumOrder.Newest -> first.thenByDescending { it.cover?.modifiedS ?: Long.MIN_VALUE }
        AlbumOrder.Count -> first.thenByDescending { it.count }
    }
    return chosen.thenBy(Collator.getInstance()) { it.name }.thenBy { it.path }
}

private const val CAMERA = "DCIM/Camera"
private val STANDARD_FOLDERS = setOf(
    "Alarms", "Android", "Audiobooks", "DCIM", CAMERA, "Documents", "Download", "Movies", "Music", "Notifications",
    "Pictures", "Podcasts", "Recordings", "Ringtones",
)
