package com.zetilace.gallery.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.core.LibraryQuery
import com.zetilace.gallery.core.MediaFilter
import com.zetilace.gallery.core.SearchTerm
import com.zetilace.gallery.core.searchTerms
import com.zetilace.gallery.data.FAVORITES
import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.SettingsStore
import com.zetilace.gallery.data.SyncStatus
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data object NeedsAccess : LibraryUiState
    data object Unsupported : LibraryUiState
    data object Failed : LibraryUiState
    data class Empty(val access: MediaAccess) : LibraryUiState
    data class Content(val grid: LibraryGrid, val access: MediaAccess) : LibraryUiState
}

/** The content of one folder, or of all favorites if [folder] is [FAVORITES]. */
data class AlbumUiState(val folder: FolderRef, val library: LibraryUiState)

class LibraryViewModel(
    private val media: MediaRepository,
    private val settings: SettingsStore,
    private val saved: SavedStateHandle,
) : ViewModel() {
    // Here rather than on the screen, so that they survive when the screen is turned.
    val selection = SelectionState()
    val albumSelection = SelectionState()
    val searchSelection = SelectionState()

    val filter: StateFlow<MediaFilter> = saved.getStateFlow(FILTER, MediaFilter.All)
    val albumFilter: StateFlow<MediaFilter> = saved.getStateFlow(ALBUM_FILTER, MediaFilter.All)

    /** True once a change could not be saved, until [onFailureShown]. */
    var hasFailed by mutableStateOf(false)
        private set

    /** Unknown until the screen is measured. */
    private val columns = MutableStateFlow<List<Int>?>(null)
    private val zone = MutableStateFlow(ZoneId.systemDefault())

    // Shared eagerly, because a grid that is dropped in the background loses the scroll position.
    val state: StateFlow<LibraryUiState> = combine(media.access, media.state, grids(null, filter), ::libraryUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState.Loading)

    /** The open album, or null. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val album: StateFlow<AlbumUiState?> = saved.getStateFlow<FolderRef?>(ALBUM, null)
        .flatMapLatest { folder ->
            if (folder == null) {
                flowOf(null)
            } else {
                val grids = if (folder == FAVORITES) {
                    grids(null, flowOf(MediaFilter.Favorites))
                } else {
                    grids(folder, albumFilter)
                }
                combine(media.access, media.state, grids) { access, library, grid ->
                    AlbumUiState(folder, libraryUiState(access, library, grid))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var searchText by mutableStateOf(saved[SEARCH] ?: "")
        private set

    /** What was found, or null without a search. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val found: StateFlow<LibraryUiState?> = run {
        val terms = saved.getStateFlow(SEARCH, "")
            .map { searchTerms(it, Locale.getDefault()) }
            .distinctUntilChanged()
        terms.map { it.isNotEmpty() }
            .distinctUntilChanged()
            .flatMapLatest { isSearching ->
                if (isSearching) {
                    val grids = grids(null, flowOf(MediaFilter.All), terms.filter { it.isNotEmpty() })
                    combine(media.access, media.state, grids, ::libraryUiState)
                } else {
                    flowOf(null)
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    fun search(text: String) {
        searchSelection.clear()
        searchText = text.take(SEARCH_LENGTH)
        saved[SEARCH] = searchText
    }

    fun openAlbum(folder: FolderRef?) {
        albumSelection.clear()
        saved[ALBUM_FILTER] = MediaFilter.All
        saved[ALBUM] = folder
    }

    /** Stays in the album if it is open. */
    fun onAlbumRenamed(old: FolderRef, new: FolderRef) {
        if (saved.get<FolderRef>(ALBUM) == old) openAlbum(new)
    }

    fun setFilter(filter: MediaFilter) {
        saved[FILTER] = filter
    }

    fun setAlbumFilter(filter: MediaFilter) {
        saved[ALBUM_FILTER] = filter
    }

    /** [ids] holds item ids by volume. */
    fun setFavorites(ids: Map<String, LongArray>, on: Boolean) {
        viewModelScope.launch { if (!media.setFavorites(ids, on)) hasFailed = true }
    }

    fun setPinned(folder: FolderRef, on: Boolean) {
        viewModelScope.launch { if (!media.setPinned(folder, on)) hasFailed = true }
    }

    fun setHidden(folder: FolderRef, on: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch { if (media.setHidden(folder, on)) onSaved() else hasFailed = true }
    }

    fun onFailureShown() {
        hasFailed = false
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
    private fun grids(
        folder: FolderRef?,
        filter: Flow<MediaFilter>,
        search: Flow<List<SearchTerm>> = flowOf(emptyList()),
    ): Flow<LibraryGrid?> {
        val generation = media.state
            .map { state -> (state as? LibraryState.Ready)?.takeIf { it.count > 0 }?.generation }
            .distinctUntilChanged()
        val order = settings.settings.filterNotNull().map { it.sortBy to it.isDescending }.distinctUntilChanged()
        val query = combine(zone, order, filter, search) { zone, (sortBy, isDescending), filter, search ->
            LibraryQuery(sortBy, isDescending, filter, folder, zone, search)
        }
        // The last one only tells that there is something new to read.
        return combine(generation, columns, query, media.marks) { generation, columns, query, _ ->
            Triple(generation, columns, query)
        }
            .mapLatest { (generation, columns, query) ->
                if (generation == null || columns == null) {
                    null
                } else {
                    media.read(query) { view ->
                        LibraryGrid(view.items, view.sections, view.volumes, columns, columns.map(view::rows))
                    }
                }
            }
            .onStart { emit(null) }
    }

    private companion object {
        const val ALBUM = "album"
        const val FILTER = "filter"
        const val ALBUM_FILTER = "albumFilter"
        const val SEARCH = "search"
        const val SEARCH_LENGTH = 100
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
