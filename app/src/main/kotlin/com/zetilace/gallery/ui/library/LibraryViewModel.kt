package com.zetilace.gallery.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.core.LibraryQuery
import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.SyncStatus
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data object NeedsAccess : LibraryUiState
    data object Unsupported : LibraryUiState
    data object Failed : LibraryUiState
    data class Empty(val access: MediaAccess) : LibraryUiState
    data class Content(val grid: LibraryGrid, val access: MediaAccess) : LibraryUiState
}

/** The content of one folder. */
data class AlbumUiState(val folder: FolderRef, val library: LibraryUiState)

class LibraryViewModel(private val media: MediaRepository, private val saved: SavedStateHandle) : ViewModel() {
    // Here rather than on the screen, so that they survive when the screen is turned.
    val selection = SelectionState()
    val albumSelection = SelectionState()

    /** Unknown until the screen is measured. */
    private val columns = MutableStateFlow<List<Int>?>(null)
    private val zone = MutableStateFlow(ZoneId.systemDefault())

    // Shared eagerly, because a grid that is dropped in the background loses the scroll position.
    val state: StateFlow<LibraryUiState> = combine(media.access, media.state, grids(folder = null), ::libraryUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState.Loading)

    /** The open album, or null. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val album: StateFlow<AlbumUiState?> = saved.getStateFlow<FolderRef?>(ALBUM, null)
        .flatMapLatest { folder ->
            if (folder == null) {
                flowOf(null)
            } else {
                combine(media.access, media.state, grids(folder)) { access, library, grid ->
                    AlbumUiState(folder, libraryUiState(access, library, grid))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun openAlbum(folder: FolderRef?) {
        albumSelection.clear()
        saved[ALBUM] = folder
    }

    /** Stays in the album if it is open. */
    fun onAlbumRenamed(old: FolderRef, new: FolderRef) {
        if (saved.get<FolderRef>(ALBUM) == old) openAlbum(new)
    }

    fun retry() = media.refresh()

    fun setColumnOptions(options: List<Int>) {
        columns.value = options
    }

    /** Dates depend on the time zone, which can change while the app is in the background. */
    fun refreshZone() {
        zone.value = ZoneId.systemDefault()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun grids(folder: FolderRef?): Flow<LibraryGrid?> {
        val generation = media.state
            .map { state -> (state as? LibraryState.Ready)?.takeIf { it.count > 0 }?.generation }
            .distinctUntilChanged()
        return combine(generation, columns, zone, ::Triple)
            .mapLatest { (generation, columns, zone) ->
                if (generation == null || columns == null) {
                    null
                } else {
                    media.read(LibraryQuery(folder = folder, zone = zone)) { view ->
                        LibraryGrid(view.items, view.sections, view.volumes, columns, columns.map(view::rows))
                    }
                }
            }
            .onStart { emit(null) }
    }

    private companion object {
        const val ALBUM = "album"
    }
}

internal fun libraryUiState(
    access: MediaAccess,
    library: LibraryState,
    grid: LibraryGrid?,
): LibraryUiState = when {
    library is LibraryState.Unsupported -> LibraryUiState.Unsupported
    access == MediaAccess.None -> LibraryUiState.NeedsAccess
    library !is LibraryState.Ready -> LibraryUiState.Loading
    library.count > 0 -> when {
        grid == null -> LibraryUiState.Loading
        grid.items.size > 0 -> LibraryUiState.Content(grid, access)
        else -> LibraryUiState.Empty(access)
    }
    else -> when (library.sync) {
        SyncStatus.Running -> LibraryUiState.Loading
        SyncStatus.Done -> LibraryUiState.Empty(access)
        SyncStatus.Failed -> LibraryUiState.Failed
    }
}
