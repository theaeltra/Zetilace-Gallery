package com.zetilace.gallery.ui.albums

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileOutcome
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.data.AlbumEntry
import com.zetilace.gallery.data.AlbumRepository
import com.zetilace.gallery.data.AlbumsContent
import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.SettingsStore
import com.zetilace.gallery.data.Storage
import com.zetilace.gallery.data.folderAt
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The dialog that asks for the name of a folder. */
sealed interface FolderEdit {
    val error: FailureReason?
    val isWorking: Boolean

    data class Create(
        val storages: List<Storage>,
        val onCreated: (AlbumEntry) -> Unit,
        override val error: FailureReason? = null,
        override val isWorking: Boolean = false,
    ) : FolderEdit

    data class Rename(
        val folder: FolderRef,
        val onRenamed: (FolderRef) -> Unit,
        override val error: FailureReason? = null,
        override val isWorking: Boolean = false,
    ) : FolderEdit
}

class AlbumsViewModel(
    media: MediaRepository,
    private val albums: AlbumRepository,
    settings: SettingsStore,
) : ViewModel() {
    /** Null until it is known. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val content: StateFlow<AlbumsContent?> = combine(
        media.state.map { (it as? LibraryState.Ready)?.generation }.distinctUntilChanged().filterNotNull(),
        albums.changes,
        media.volumes,
        media.marks,
        settings.settings.filterNotNull().map { it.albumOrder }.distinctUntilChanged(),
    ) { _, _, _, _, order -> order }
        .mapLatest { order -> albums.load(order) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var edit by mutableStateOf<FolderEdit?>(null)
        private set

    fun askForNewFolder(onCreated: (AlbumEntry) -> Unit = {}) {
        val storages = content.value?.storages.orEmpty()
        if (storages.isNotEmpty()) edit = FolderEdit.Create(storages, onCreated)
    }

    fun askForNewName(folder: FolderRef, onRenamed: (FolderRef) -> Unit) {
        edit = FolderEdit.Rename(folder, onRenamed)
    }

    fun create(storage: Storage, name: String) {
        val edit = edit as? FolderEdit.Create ?: return
        if (edit.isWorking) return
        this.edit = edit.copy(error = null, isWorking = true)
        viewModelScope.launch {
            when (val outcome = albums.create(storage, name)) {
                is FileOutcome.Done -> {
                    dismissEdit()
                    val folder = folderAt(storage.volume, storage.root, outcome.path)
                    edit.onCreated(AlbumEntry(folder, File(outcome.path).name, outcome.path, 0, null))
                }
                else -> this@AlbumsViewModel.edit = edit.copy(error = outcome.reason())
            }
        }
    }

    fun rename(name: String) {
        val edit = edit as? FolderEdit.Rename ?: return
        if (edit.isWorking) return
        this.edit = edit.copy(error = null, isWorking = true)
        viewModelScope.launch {
            val outcome = albums.rename(edit.folder, name)
            if (outcome is FileOutcome.Done) {
                dismissEdit()
                edit.onRenamed(FolderRef(edit.folder.volume, siblingPath(edit.folder.path, File(outcome.path).name)))
            } else {
                this@AlbumsViewModel.edit = edit.copy(error = outcome.reason())
            }
        }
    }

    fun dismissEdit() {
        edit = null
    }

    private fun FileOutcome.reason(): FailureReason = (this as? FileOutcome.Failed)?.reason ?: FailureReason.Other
}

internal fun siblingPath(path: String, name: String): String =
    if ('/' in path) path.substringBeforeLast('/') + "/" + name else name
