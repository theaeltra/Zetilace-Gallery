package com.zetilace.gallery.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.zetilace.gallery.core.AlbumList
import com.zetilace.gallery.core.FolderMarks
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.core.LibraryQuery
import com.zetilace.gallery.core.LibraryView
import com.zetilace.gallery.core.MediaLibrary
import com.zetilace.gallery.core.NativeCore
import com.zetilace.gallery.core.UserData
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SyncStatus { Running, Done, Failed }

sealed interface LibraryState {
    data object Loading : LibraryState

    /** The APK has no native library for this device. */
    data object Unsupported : LibraryState

    /** [generation] changes whenever the media does. */
    data class Ready(val generation: Long, val count: Int, val sync: SyncStatus) : LibraryState
}

/** Owns the media index and keeps it up to date while the app is visible. */
class MediaRepository(private val context: Context, private val scope: CoroutineScope) {
    private val _access = MutableStateFlow(MediaAccess.None)
    val access: StateFlow<MediaAccess> = _access.asStateFlow()

    private val _state = MutableStateFlow<LibraryState>(LibraryState.Loading)
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    private val _volumes = MutableStateFlow<List<MediaVolume>>(emptyList())

    /** Mounted volumes, as of the last sync. */
    val volumes: StateFlow<List<MediaVolume>> = _volumes.asStateFlow()

    private val _marks = MutableStateFlow(0)

    /** Changes with favorites, pinned and hidden folders. */
    val marks: StateFlow<Int> = _marks.asStateFlow()

    private val library = CompletableDeferred<MediaLibrary>()

    /** Set before [library]. Null if it cannot be read, in which case nothing is overwritten either. */
    private var user: UserData? = null
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val isFullSyncWanted = AtomicBoolean()
    private var started = false
    private var visibleActivities = 0

    private val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) {
            requests.trySend(Unit)
        }
    }

    private val mounts = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            isFullSyncWanted.set(true)
            requests.trySend(Unit)
        }
    }

    /** Call on the main thread, as with all functions here. */
    fun onStart() {
        // A new activity starts before the one it replaces stops.
        if (visibleActivities++ == 0) {
            context.contentResolver.registerContentObserver(
                Uri.parse("content://${MediaStore.AUTHORITY}"),
                true,
                observer,
            )
            ContextCompat.registerReceiver(context, mounts, MOUNTS, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        if (!started) {
            started = true
            scope.launch(Dispatchers.IO) { keepInSync() }
        }
    }

    fun onStop() {
        if (--visibleActivities == 0) {
            context.contentResolver.unregisterContentObserver(observer)
            context.unregisterReceiver(mounts)
        }
    }

    /** Checks permissions and media again. Both can change whenever the app is not in front. */
    fun refresh() {
        isFullSyncWanted.set(true)
        _access.value = currentMediaAccess(context)
        requests.trySend(Unit)
    }

    /** Runs [block] with a sorted view of the current media. The view is closed afterwards. */
    suspend fun <T> read(query: LibraryQuery, block: (LibraryView) -> T): T =
        withContext(Dispatchers.IO) { library.await().view(query).use(block) }

    suspend fun albums(): AlbumList = withContext(Dispatchers.IO) { library.await().albums() }

    /** Absolute paths of [ids], which holds item ids by volume. Items that are gone are left out. */
    suspend fun paths(ids: Map<String, LongArray>): List<String> = withContext(Dispatchers.IO) {
        val library = library.await()
        ids.flatMap { (volume, items) -> library.paths(volume, items).filterNotNull() }
    }

    suspend fun folderMarks(): FolderMarks = withContext(Dispatchers.IO) {
        library.await()
        user?.folders() ?: FolderMarks.None
    }

    /** [ids] holds item ids by volume. This and the functions below return false if the change cannot be saved. */
    suspend fun setFavorites(ids: Map<String, LongArray>, on: Boolean): Boolean = mark { library, user ->
        for ((volume, items) in ids) library.setFavorites(user, volume, items, on)
    }

    suspend fun setPinned(folder: FolderRef, on: Boolean): Boolean = mark { _, user -> user.setPinned(folder, on) }

    suspend fun setHidden(folder: FolderRef, on: Boolean): Boolean = mark { _, user -> user.setHidden(folder, on) }

    /** [moves] holds old and new absolute paths. */
    internal suspend fun filesMoved(moves: List<Pair<String, String>>): Boolean = mark { _, user ->
        val volumes = mediaVolumes(context)
        val places = moves.mapNotNull { (from, to) ->
            placeOf(from, volumes)?.let { old -> placeOf(to, volumes)?.let { old to it } }
        }
        if (places.isNotEmpty()) user.filesMoved(places)
    }

    internal suspend fun folderRenamed(old: FolderRef, new: FolderRef): Boolean =
        mark { _, user -> user.folderRenamed(old, new) }

    private suspend fun mark(change: (MediaLibrary, UserData) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val library = library.await()
        val user = user ?: return@withContext false
        try {
            change(library, user)
            true
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not save what the user decided", e)
            false
        } finally {
            _marks.update { it + 1 }
        }
    }

    private fun openUserData(file: File): UserData? = try {
        UserData(file)
    } catch (e: RuntimeException) {
        Log.e(TAG, "Could not read what the user decided", e)
        null
    }

    private suspend fun keepInSync() {
        try {
            NativeCore.load()
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "No native library", e)
            _state.value = LibraryState.Unsupported
            return
        }
        if (TestData.isOn(context)) return showTestData()
        user = openUserData(File(context.filesDir, "user.zgu"))
        val library = MediaLibrary(File(context.filesDir, "index.zgi"), user)
        this.library.complete(library)
        val sync = MediaStoreSync(context, library)
        var status = SyncStatus.Running
        fun publish() {
            _state.value = LibraryState.Ready(library.generation, library.count, status)
        }
        publish()

        for (request in requests) {
            if (status == SyncStatus.Done) {
                // Changes tend to come in bursts.
                delay(SETTLE_MS)
                requests.tryReceive()
            }
            val access = currentMediaAccess(context)
            if (access == MediaAccess.None) continue
            _volumes.value = mediaVolumes(context)
            try {
                if (library.count == 0) {
                    sync.addNewest()
                    if (library.count > 0) publish()
                }
                val isFull = isFullSyncWanted.getAndSet(false)
                status = if (sync.run(access, isFull)) SyncStatus.Done else SyncStatus.Failed
            } catch (e: RuntimeException) {
                Log.e(TAG, "Sync failed", e)
                status = SyncStatus.Failed
            }
            if (currentMediaAccess(context) != access) requests.trySend(Unit)
            publish()
            try {
                library.save()
            } catch (e: RuntimeException) {
                // Only a cache. The next start is slower without it.
                Log.w(TAG, "Could not save the index", e)
            }
        }
    }

    /** Debug builds only, see [TestData]. */
    private suspend fun showTestData() {
        access.first { it != MediaAccess.None }
        val library = MediaLibrary(File(context.cacheDir, "test.zgi"))
        TestData.fill(context, library)
        this.library.complete(library)
        _state.value = LibraryState.Ready(library.generation, library.count, SyncStatus.Done)
    }

    private companion object {
        const val TAG = "MediaRepository"
        const val SETTLE_MS = 500L

        val MOUNTS = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
    }
}
