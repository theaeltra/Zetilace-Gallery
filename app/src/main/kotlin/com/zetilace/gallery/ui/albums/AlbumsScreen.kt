package com.zetilace.gallery.ui.albums

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.data.AlbumEntry
import com.zetilace.gallery.data.AlbumsContent
import com.zetilace.gallery.data.MediaThumb
import com.zetilace.gallery.data.Storage
import com.zetilace.gallery.data.thumbRequest
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** [content] is null while it is loading. */
@Composable
internal fun AlbumsScreen(
    content: AlbumsContent?,
    state: LazyGridState,
    bottomPadding: Dp,
    actions: @Composable RowScope.() -> Unit,
    onNewFolder: () -> Unit,
    onOpen: (FolderRef) -> Unit,
) = AlbumGrid(state, bottomPadding) {
    item(key = "title", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
        ScreenTitle(stringResource(R.string.albums_title), start = 8.dp) {
            if (content != null) BarButton(ZetilaceIcons.Add, R.string.folder_new, onNewFolder)
            actions()
        }
    }
    if (content == null) {
        item(key = "loading", span = { GridItemSpan(maxLineSpan) }, contentType = "text") {
            GridText(stringResource(R.string.library_loading))
        }
        return@AlbumGrid
    }
    item(key = "favorites", span = { GridItemSpan(maxLineSpan) }, contentType = "favorites") {
        FavoritesRow(content.favorites) { onOpen(content.favorites.folder) }
    }
    for (storage in content.storages) {
        item(key = storage.volume, span = { GridItemSpan(maxLineSpan) }, contentType = "storage") {
            StorageHeader(storage)
        }
        val albums = storage.albums.filterNot { it.isHidden }
        if (albums.isEmpty()) {
            item(key = "${storage.volume}:", span = { GridItemSpan(maxLineSpan) }, contentType = "text") {
                GridText(stringResource(R.string.albums_empty))
            }
        }
        items(
            items = albums,
            key = { "${storage.volume}/${it.folder.path}" },
            contentType = { "album" },
        ) { album ->
            AlbumCell(album) { onOpen(album.folder) }
        }
    }
}

@Composable
internal fun HiddenAlbumsScreen(
    albums: List<AlbumEntry>,
    state: LazyGridState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (FolderRef) -> Unit,
) = AlbumGrid(state, bottomPadding) {
    item(key = "title", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
        ScreenTitle(stringResource(R.string.settings_hidden), onBack, start = 0.dp)
    }
    item(key = "note", span = { GridItemSpan(maxLineSpan) }, contentType = "text") {
        GridText(stringResource(if (albums.isEmpty()) R.string.settings_hidden_none else R.string.hidden_note))
    }
    items(
        items = albums,
        key = { "${it.folder.volume}/${it.folder.path}" },
        contentType = { "album" },
    ) { album ->
        AlbumCell(album) { onOpen(album.folder) }
    }
}

@Composable
private fun AlbumGrid(state: LazyGridState, bottomPadding: Dp, content: LazyGridScope.() -> Unit) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal)),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed((maxWidth / AlbumWidth).toInt().coerceAtLeast(2)),
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(
                start = 8.dp,
                top = stableInsets.asPaddingValues().calculateTopPadding(),
                end = 8.dp,
                bottom = 16.dp + bottomPadding,
            ),
            content = content,
        )
    }
}

@Composable
private fun GridText(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        style = ZetilaceTheme.typography.body,
        color = ZetilaceTheme.colors.textSecondary,
    )
}

/** The name of a storage and what is left of it. */
@Composable
internal fun StorageHeader(storage: Storage, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, top = 16.dp, end = 8.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = storage.label,
            modifier = Modifier.weight(1f),
            style = ZetilaceTheme.typography.sectionTitle,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (storage.freeBytes != null) {
            Text(
                text = stringResource(
                    R.string.storage_free,
                    Formatter.formatShortFileSize(context, storage.freeBytes),
                ),
                style = ZetilaceTheme.typography.caption,
                color = ZetilaceTheme.colors.textSecondary,
            )
        }
    }
}

/** Always there, so that it is clear where favorites go. */
@Composable
private fun FavoritesRow(favorites: AlbumEntry, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(CoverShape)
            .background(ZetilaceTheme.colors.surface)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumCover(favorites.cover, Modifier.size(64.dp).clip(CoverShape), ZetilaceIcons.Heart)
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.filter_favorites),
                style = ZetilaceTheme.typography.sectionTitle,
                color = ZetilaceTheme.colors.textPrimary,
            )
            Text(
                text = countText(R.plurals.media_count, favorites.count),
                style = ZetilaceTheme.typography.caption,
                color = ZetilaceTheme.colors.textSecondary,
            )
        }
        Icon(
            imageVector = ZetilaceIcons.HeartFilled,
            contentDescription = null,
            modifier = Modifier.padding(end = 8.dp).size(24.dp),
            tint = ZetilaceTheme.colors.accent,
        )
    }
}

@Composable
private fun AlbumCell(album: AlbumEntry, onOpen: () -> Unit) {
    val count = countText(R.plurals.media_count, album.count)
    val pinned = if (album.isPinned) stringResource(R.string.album_pinned) else null
    val description = listOfNotNull(album.name, count, pinned).joinToString()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CoverShape)
            .clickable(onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(8.dp),
    ) {
        AlbumCover(album.cover, Modifier.fillMaxWidth().aspectRatio(1f).clip(CoverShape))
        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = album.name,
                modifier = Modifier.weight(1f, fill = false),
                style = ZetilaceTheme.typography.body,
                color = ZetilaceTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (album.isPinned) MarkIcon(ZetilaceIcons.Pin)
        }
        Text(
            text = count,
            style = ZetilaceTheme.typography.caption,
            color = ZetilaceTheme.colors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun MarkIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, Modifier.size(16.dp), tint = ZetilaceTheme.colors.textSecondary)
}

/** The [icon] if there is no [cover], or if it cannot be shown. */
@Composable
internal fun AlbumCover(cover: MediaThumb?, modifier: Modifier, icon: ImageVector = ZetilaceIcons.Folder) {
    val context = LocalContext.current
    var isMissing by remember(cover) { mutableStateOf(cover == null) }
    Box(modifier.background(ZetilaceTheme.colors.surfaceSubtle), contentAlignment = Alignment.Center) {
        if (cover == null || isMissing) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = ZetilaceTheme.colors.textSecondary,
            )
        } else {
            AsyncImage(
                model = remember(cover, context) { thumbRequest(context, cover) },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                onError = { isMissing = true },
                contentScale = ContentScale.Crop,
            )
        }
    }
}

private val AlbumWidth = 200.dp
private val CoverShape = RoundedCornerShape(12.dp)
