package com.zetilace.gallery.ui.trash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.core.TrashedFile
import com.zetilace.gallery.data.FileJobs
import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

class TrashViewModel(media: MediaRepository, jobs: FileJobs) : ViewModel() {
    /** Null until it is known. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val files: StateFlow<List<TrashedFile>?> =
        combine(media.state, media.volumes, jobs.trashChanges) { state, _, _ -> state is LibraryState.Ready }
            .mapLatest { isReady -> if (isReady) jobs.trash() else null }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    /** Paths. */
    var selected by mutableStateOf(emptySet<String>())
        private set

    /** What the user is asked about before it is deleted for good. */
    var toDelete by mutableStateOf<List<TrashedFile>?>(null)
        private set

    fun toggle(file: TrashedFile) {
        selected = if (file.path in selected) selected - file.path else selected + file.path
    }

    fun selectAll() {
        selected = files.value.orEmpty().mapTo(HashSet()) { it.path }
    }

    fun clear() {
        selected = emptySet()
    }

    fun selectedFiles(): List<TrashedFile> = files.value.orEmpty().filter { it.path in selected }

    fun askToDelete(files: List<TrashedFile>) {
        toDelete = files.ifEmpty { null }
    }

    fun dismissDelete() {
        toDelete = null
    }

    private companion object {
        const val STOP_MS = 5_000L
    }
}
