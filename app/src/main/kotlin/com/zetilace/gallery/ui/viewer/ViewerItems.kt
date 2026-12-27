package com.zetilace.gallery.ui.viewer

import android.net.Uri
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.MediaThumb
import com.zetilace.gallery.data.ThumbSize
import com.zetilace.gallery.data.mediaUri
import com.zetilace.gallery.ui.library.LibraryGrid

data class ViewerItem(
    val uri: Uri,
    val kind: MediaKind,
    /** Null for files opened from other apps. */
    val thumb: MediaThumb?,
)

/** What the viewer pages through. */
interface ViewerItems {
    val size: Int
    operator fun get(index: Int): ViewerItem

    fun isFavorite(index: Int): Boolean

    /** Unique and the same for an item in every list. */
    fun key(index: Int): Long
}

class LibraryItems(val grid: LibraryGrid) : ViewerItems {
    override val size: Int get() = grid.items.size

    override fun get(index: Int): ViewerItem {
        val thumb = grid.thumb(index, ThumbSize.Large)
        return ViewerItem(mediaUri(thumb.volume, thumb.id, thumb.kind), thumb.kind, thumb)
    }

    override fun isFavorite(index: Int): Boolean = grid.items.isFavorite(index)

    override fun key(index: Int): Long =
        (grid.items.volume(index).toLong() shl VOLUME_SHIFT) or
            (grid.items.id(index) and ((1L shl VOLUME_SHIFT) - 1))

    private companion object {
        const val VOLUME_SHIFT = 52
    }
}

class SingleItem(private val item: ViewerItem) : ViewerItems {
    override val size: Int get() = 1
    override fun get(index: Int): ViewerItem = item
    override fun isFavorite(index: Int): Boolean = false
    override fun key(index: Int): Long = 0
}
