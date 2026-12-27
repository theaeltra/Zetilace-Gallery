package com.zetilace.gallery.ui.locked

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.data.FilesProvider
import com.zetilace.gallery.root.LockedFile
import com.zetilace.gallery.root.LockedFolder
import com.zetilace.gallery.root.RootFiles
import com.zetilace.gallery.ui.viewer.ViewerItem
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Folders that need root. Nothing here asks for root unless the user has just tapped something that needs it. */
class LockedViewModel(private val root: RootFiles) : ViewModel() {
    var isAsking by mutableStateOf(false)
        private set

    /** Root was refused or taken away. */
    var wasRefused by mutableStateOf(false)
        private set

    /** Root was lost while files were read. Opening the folders again asks for it. */
    var wasLost by mutableStateOf(false)
        private set

    var isLoading by mutableStateOf(false)
        private set

    /** Null until they are loaded. */
    var folders by mutableStateOf<List<LockedFolder>?>(null)
        private set

    /** Some folders are missing in [folders]. */
    var isIncomplete by mutableStateOf(false)
        private set

    var opened by mutableStateOf<LockedFolder?>(null)
        private set

    var isSelecting by mutableStateOf(false)
        private set

    /** Paths. */
    var selected by mutableStateOf(emptySet<String>())
        private set

    var viewed by mutableStateOf<ViewerItem?>(null)
        private set

    /** How many files were read of how many. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    var hasFailed by mutableStateOf(false)
        private set

    private var reading: Job? = null

    fun turn(on: Boolean) {
        if (isAsking) return
        isAsking = true
        wasRefused = false
        wasLost = false
        viewModelScope.launch {
            if (on) wasRefused = !root.turnOn() else root.turnOff()
            isAsking = false
        }
    }

    fun load() {
        if (isLoading) return
        isLoading = true
        close()
        folders = null
        wasLost = false
        viewModelScope.launch {
            root.clean().join()
            val found = root.folders()
            folders = found?.folders
            isIncomplete = found?.isComplete == false
            wasRefused = found == null
            isLoading = false
        }
    }

    fun open(folder: LockedFolder) {
        opened = folder
    }

    fun close() {
        clear()
        opened = null
    }

    fun beginSelecting() {
        isSelecting = true
    }

    /** Removes the copies that were made to show files. */
    fun leave() {
        close()
        root.clean()
    }

    override fun onCleared() {
        root.clean()
    }

    fun toggle(file: LockedFile) {
        if (progress != null) return
        selected = if (file.path in selected) selected - file.path else selected + file.path
    }

    fun selectAll() {
        if (progress == null) selected = opened?.files.orEmpty().mapTo(HashSet()) { it.path }
    }

    /** Also stops reading. */
    fun clear() {
        reading?.cancel()
        reading = null
        progress = null
        isSelecting = false
        selected = emptySet()
    }

    fun view(file: LockedFile) {
        if (progress != null) return
        read(listOf(file)) { (copy) ->
            viewed = ViewerItem(FilesProvider.lockedUri(root.show(copy)), file.kind, thumb = null)
        }
    }

    fun closeViewer() {
        viewed = null
        root.hide()
    }

    /** Hands over readable copies of the selected files. */
    fun readSelected(onRead: (List<String>) -> Unit) {
        if (progress != null) return
        val files = opened?.files.orEmpty().filter { it.path in selected }
        read(files) { copies -> onRead(copies.map { it.path }) }
    }

    fun onFailureShown() {
        hasFailed = false
    }

    private fun read(files: List<LockedFile>, onRead: (List<File>) -> Unit) {
        if (files.isEmpty()) return
        progress = 0 to files.size
        reading = viewModelScope.launch {
            val copies = files.mapIndexedNotNull { at, file ->
                root.fetch(file).also { progress = at + 1 to files.size }
            }
            progress = null
            // Never pretends that a part is everything.
            if (copies.size == files.size) {
                onRead(copies)
                return@launch
            }
            root.clean()
            if (root.isConnected) {
                hasFailed = true
            } else {
                close()
                folders = null
                wasLost = true
            }
        }
    }
}
