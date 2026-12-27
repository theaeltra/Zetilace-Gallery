package com.zetilace.gallery.ui.edit

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zetilace.gallery.data.CardAccess
import com.zetilace.gallery.data.CropArea
import com.zetilace.gallery.data.EditPhoto
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.PhotoEdit
import com.zetilace.gallery.data.PhotoEditor
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface EditState {
    data object Loading : EditState
    data object Failed : EditState
    data class Ready(
        val photo: EditPhoto,
        val edit: PhotoEdit,
        val shape: CropShape = CropShape.Free,
        val isSaving: Boolean = false,
    ) : EditState {
        val isChanged: Boolean get() = edit != PhotoEdit(photo.turn)

        /** Size of what is seen before it is cropped. */
        val width: Int get() = if (edit.turn.isSideways) photo.height else photo.width
        val height: Int get() = if (edit.turn.isSideways) photo.width else photo.height
        val ratio: Float? get() = shape.ratioOn(width, height)
    }
}

enum class EditNotice { NotSaved, Smaller }

class EditViewModel(
    private val media: MediaRepository,
    private val editor: PhotoEditor,
    private val cardAccess: CardAccess,
) : ViewModel() {
    /** Null while no photo is edited. */
    var state by mutableStateOf<EditState?>(null)
        private set

    var notice by mutableStateOf<EditNotice?>(null)
        private set

    private var work: Job? = null

    /** Copies on their way to their folder. */
    private var saves = 0

    /** One at a time, because large photos need a lot of memory. */
    private val writing = Mutex()

    fun open(volume: String, id: Long) {
        work?.cancel()
        state = EditState.Loading
        work = viewModelScope.launch {
            if (saves == 0) editor.clean()
            val photo = media.paths(mapOf(volume to longArrayOf(id))).firstOrNull()?.let { editor.load(it) }
            state = if (photo == null) EditState.Failed else EditState.Ready(photo, PhotoEdit(photo.turn))
        }
    }

    /** Does not stop a copy that is being saved. */
    fun close() {
        work?.cancel()
        state = null
    }

    fun change(edit: (PhotoEdit) -> PhotoEdit) = update { it.copy(edit = edit(it.edit)) }

    fun crop(area: CropArea) = change { it.copy(crop = area) }

    fun shape(shape: CropShape) = update {
        val ratio = shape.ratioOn(it.width, it.height)
        it.copy(shape = shape, edit = if (ratio == null) it.edit else it.edit.copy(crop = largestArea(ratio)))
    }

    fun reset() = update { EditState.Ready(it.photo, PhotoEdit(it.photo.turn)) }

    /**
     * [keep] gets a file of this app and the path that it is meant for, and returns true once it is there. Until then
     * the photo stays open, so that the changes can be saved again.
     */
    fun save(keep: suspend (file: String, target: String) -> Boolean) {
        val ready = state as? EditState.Ready ?: return
        if (ready.isSaving || !ready.isChanged) return
        val shown = ready.copy(isSaving = true)
        state = shown
        // Another photo may be open by the time this is done.
        fun show(next: EditState?) {
            if (state === shown) state = next
        }
        saves++
        viewModelScope.launch {
            try {
                // Asked first, so that nothing is lost if the answer is no.
                if (!cardAccess.ensure(listOf(ready.photo.path))) {
                    show(ready)
                    return@launch
                }
                val edited = writing.withLock { editor.write(ready.photo, ready.edit) }
                val isKept = keep(edited.path, "${File(ready.photo.path).parent}/${edited.name}")
                editor.discard(edited)
                if (!isKept) throw IOException("The copy did not reach its folder")
                if (edited.isSmaller) notice = EditNotice.Smaller
                show(null)
            } catch (e: IOException) {
                Log.w(TAG, "Could not write the edited copy", e)
                notice = EditNotice.NotSaved
                show(ready)
            } finally {
                saves--
            }
        }
    }

    fun onNoticeShown() {
        notice = null
    }

    private fun update(change: (EditState.Ready) -> EditState.Ready) {
        val ready = state as? EditState.Ready ?: return
        if (!ready.isSaving) state = change(ready)
    }

    private companion object {
        const val TAG = "EditViewModel"
    }
}
