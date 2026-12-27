package com.zetilace.gallery.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.SyncStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data object NeedsAccess : LibraryUiState
    data object Unsupported : LibraryUiState
    data object Failed : LibraryUiState
    data class Empty(val access: MediaAccess) : LibraryUiState
    data class Content(val count: Int, val access: MediaAccess) : LibraryUiState
}

class LibraryViewModel(private val media: MediaRepository) : ViewModel() {
    val state: StateFlow<LibraryUiState> = combine(media.access, media.state, ::libraryUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState.Loading)

    fun retry() = media.refresh()
}

internal fun libraryUiState(access: MediaAccess, library: LibraryState): LibraryUiState = when {
    library is LibraryState.Unsupported -> LibraryUiState.Unsupported
    access == MediaAccess.None -> LibraryUiState.NeedsAccess
    library !is LibraryState.Ready -> LibraryUiState.Loading
    library.count > 0 -> LibraryUiState.Content(library.count, access)
    else -> when (library.sync) {
        SyncStatus.Running -> LibraryUiState.Loading
        SyncStatus.Done -> LibraryUiState.Empty(access)
        SyncStatus.Failed -> LibraryUiState.Failed
    }
}
