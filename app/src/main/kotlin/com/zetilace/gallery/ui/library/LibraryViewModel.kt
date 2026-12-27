package com.zetilace.gallery.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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

class LibraryViewModel(private val media: MediaRepository) : ViewModel() {
    /** Unknown until the screen is measured. */
    private val columns = MutableStateFlow<List<Int>?>(null)
    private val zone = MutableStateFlow(ZoneId.systemDefault())

    // Shared eagerly, because a grid that is dropped in the background loses the scroll position.
    val state: StateFlow<LibraryUiState> = combine(media.access, media.state, grids(), ::libraryUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState.Loading)

    fun retry() = media.refresh()

    fun setColumnOptions(options: List<Int>) {
        columns.value = options
    }

    /** Dates depend on the time zone, which can change while the app is in the background. */
    fun refreshZone() {
        zone.value = ZoneId.systemDefault()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun grids(): Flow<LibraryGrid?> {
        val generation = media.state
            .map { state -> (state as? LibraryState.Ready)?.takeIf { it.count > 0 }?.generation }
            .distinctUntilChanged()
        return combine(generation, columns, zone, ::Triple)
            .mapLatest { (generation, columns, zone) ->
                if (generation == null || columns == null) {
                    null
                } else {
                    media.read(LibraryQuery(zone = zone)) { view ->
                        LibraryGrid(view.items, view.sections, view.volumes, columns, columns.map(view::rows))
                    }
                }
            }
            .onStart { emit(null) }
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
    library.count > 0 -> grid?.let { LibraryUiState.Content(it, access) } ?: LibraryUiState.Loading
    else -> when (library.sync) {
        SyncStatus.Running -> LibraryUiState.Loading
        SyncStatus.Done -> LibraryUiState.Empty(access)
        SyncStatus.Failed -> LibraryUiState.Failed
    }
}
