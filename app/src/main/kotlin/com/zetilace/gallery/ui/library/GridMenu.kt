package com.zetilace.gallery.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.zetilace.gallery.R
import com.zetilace.gallery.core.MediaFilter
import com.zetilace.gallery.core.SortBy
import com.zetilace.gallery.data.Settings
import com.zetilace.gallery.ui.components.MenuItem
import com.zetilace.gallery.ui.components.MenuTitle
import com.zetilace.gallery.ui.components.MoreMenu

/** What to show in a grid and in which order. [first] comes before that. Without a [filter] there is only the order. */
@Composable
internal fun GridMenu(
    filter: MediaFilter?,
    settings: Settings,
    onFilter: (MediaFilter) -> Unit,
    onSort: (SortBy, isDescending: Boolean) -> Unit,
    first: @Composable ColumnScope.(close: () -> Unit) -> Unit = {},
) = MoreMenu { close ->
    first(close)
    if (filter != null) {
        MenuTitle(R.string.filter_title)
        for (choice in MediaFilter.entries) {
            MenuItem(choice.label, isChecked = choice == filter) {
                close()
                onFilter(choice)
            }
        }
    }
    MenuTitle(R.string.sort_title)
    SortItems(settings, close, onSort)
}

@Composable
internal fun SortItems(settings: Settings, close: () -> Unit, onSort: (SortBy, isDescending: Boolean) -> Unit) {
    for (choice in SortBy.entries) {
        MenuItem(choice.label, isChecked = choice == settings.sortBy) {
            close()
            if (choice != settings.sortBy) onSort(choice, choice.isUsuallyDescending)
        }
    }
    MenuItem(settings.sortBy.reverseLabel, isChecked = settings.isDescending != settings.sortBy.isUsuallyDescending) {
        close()
        onSort(settings.sortBy, !settings.isDescending)
    }
}

/** New and large first, but names from A to Z. */
private val SortBy.isUsuallyDescending: Boolean get() = this != SortBy.Name

@get:StringRes
internal val SortBy.label: Int
    get() = when (this) {
        SortBy.Taken -> R.string.sort_taken
        SortBy.Modified -> R.string.sort_modified
        SortBy.Name -> R.string.sort_name
        SortBy.Size -> R.string.sort_size
    }

@get:StringRes
private val SortBy.reverseLabel: Int
    get() = when (this) {
        SortBy.Taken, SortBy.Modified -> R.string.sort_oldest_first
        SortBy.Name -> R.string.sort_z_to_a
        SortBy.Size -> R.string.sort_smallest_first
    }

@get:StringRes
private val MediaFilter.label: Int
    get() = when (this) {
        MediaFilter.All -> R.string.filter_all
        MediaFilter.Photos -> R.string.filter_photos
        MediaFilter.Videos -> R.string.filter_videos
        MediaFilter.Favorites -> R.string.filter_favorites
    }
