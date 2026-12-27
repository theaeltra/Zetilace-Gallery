package com.zetilace.gallery.ui.albums

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import com.zetilace.gallery.R
import com.zetilace.gallery.data.AlbumOrder
import com.zetilace.gallery.ui.components.MenuItem

@Composable
internal fun AlbumOrderItems(order: AlbumOrder, close: () -> Unit, onOrder: (AlbumOrder) -> Unit) {
    for (choice in AlbumOrder.entries) {
        MenuItem(choice.label, isChecked = choice == order) {
            close()
            onOrder(choice)
        }
    }
}

@get:StringRes
internal val AlbumOrder.label: Int
    get() = when (this) {
        AlbumOrder.Name -> R.string.sort_name
        AlbumOrder.Newest -> R.string.sort_newest
        AlbumOrder.Count -> R.string.sort_count
    }
