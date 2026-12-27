package com.zetilace.gallery.data

import android.content.Context
import androidx.core.content.edit
import com.zetilace.gallery.core.FolderRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

/**
 * Folders to remember: those created here, because MediaStore does not list folders without media, and those used
 * last as a target. Blocking, so keep it off the main thread.
 */
class FolderStore(context: Context) {
    private val preferences by lazy { context.getSharedPreferences("folders", Context.MODE_PRIVATE) }

    private val _changes = MutableStateFlow(0)

    /** Changes with every write. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun created(): List<FolderRef> = read(CREATED)

    fun recent(): List<FolderRef> = read(RECENT)

    fun addCreated(folder: FolderRef) = change(CREATED) { (it + folder).distinct() }

    fun use(folder: FolderRef) = change(RECENT) { (listOf(folder) + it).distinct().take(RECENT_LIMIT) }

    /** Also moves the folders inside of [old]. */
    fun rename(old: FolderRef, new: FolderRef) {
        change(CREATED) { renamed(it, old, new) }
        change(RECENT) { renamed(it, old, new) }
    }

    /** Volume names have no slash, so the first one ends the volume. */
    private fun read(key: String): List<FolderRef> {
        val values = JSONArray(preferences.getString(key, null) ?: return emptyList())
        return List(values.length()) {
            val value = values.getString(it)
            FolderRef(value.substringBefore('/'), value.substringAfter('/'))
        }.distinct()
    }

    @Synchronized
    private fun change(key: String, transform: (List<FolderRef>) -> List<FolderRef>) {
        val values = transform(read(key)).map { "${it.volume}/${it.path}" }
        // Written at once: a folder that is renamed on the storage but not here would disappear once it is empty.
        preferences.edit(commit = true) { putString(key, JSONArray(values).toString()) }
        _changes.update { it + 1 }
    }

    private companion object {
        const val CREATED = "created"
        const val RECENT = "recent"
        const val RECENT_LIMIT = 6
    }
}

/** A folder that was deleted elsewhere may still be listed under the new name, so the result could hold it twice. */
internal fun renamed(folders: List<FolderRef>, old: FolderRef, new: FolderRef): List<FolderRef> = folders.map {
    when {
        it == old -> new
        it.volume == old.volume && it.path.startsWith(old.path + "/") ->
            FolderRef(new.volume, new.path + it.path.substring(old.path.length))
        else -> it
    }
}.distinct()
