package com.zetilace.gallery.ui.locked

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.zetilace.gallery.R
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.ThumbSize
import com.zetilace.gallery.root.LockedFile
import com.zetilace.gallery.root.LockedFolder
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.MessagePane
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.library.SelectionMark
import com.zetilace.gallery.ui.theme.ZetilaceTheme

@Composable
internal fun LockedScreen(model: LockedViewModel, bottomPadding: Dp, onBack: () -> Unit) {
    ReadFailure(model)
    val folders = model.folders
    val opened = model.opened
    if (folders.isNullOrEmpty()) {
        return MessagePane(
            title = stringResource(R.string.locked_title),
            text = stringResource(
                when {
                    folders == null -> R.string.locked_loading
                    model.isIncomplete -> R.string.locked_incomplete
                    else -> R.string.locked_empty
                },
            ),
            bottomPadding = bottomPadding,
            onBack = onBack,
        )
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        if (opened == null) {
            ScreenTitle(stringResource(R.string.locked_title), onBack)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp + bottomPadding)) {
                if (model.isIncomplete) {
                    item(key = "incomplete") {
                        Text(
                            text = stringResource(R.string.locked_incomplete),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = ZetilaceTheme.typography.caption,
                            color = ZetilaceTheme.colors.textSecondary,
                        )
                    }
                }
                items(folders, key = { it.path }) { folder -> FolderRow(folder) { model.open(folder) } }
            }
        } else {
            FolderTitle(model, opened)
            LazyVerticalGrid(
                columns = GridCells.Adaptive(CellWidth),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp + bottomPadding),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(opened.files, key = { it.path }) { file ->
                    LockedCell(
                        file = file,
                        isSelecting = model.isSelecting,
                        isSelected = file.path in model.selected,
                        onClick = { if (model.isSelecting) model.toggle(file) else model.view(file) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderTitle(model: LockedViewModel, folder: LockedFolder) {
    val progress = model.progress
    if (progress != null) {
        ScreenTitle(stringResource(R.string.locked_reading, progress.first, progress.second), start = 16.dp) {
            BarButton(ZetilaceIcons.Close, R.string.cancel, model::clear)
        }
    } else if (model.isSelecting) {
        ScreenTitle(countText(R.plurals.selected_count, model.selected.size), start = 16.dp) {
            BarButton(ZetilaceIcons.Check, R.string.select_all, model::selectAll)
            BarButton(ZetilaceIcons.Close, R.string.select_cancel, model::clear)
        }
    } else {
        ScreenTitle(folder.name.substringAfterLast('/'), model::close) {
            BarButton(ZetilaceIcons.Select, R.string.select, model::beginSelecting)
        }
    }
}

@Composable
private fun FolderRow(folder: LockedFolder, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(folder.name, style = ZetilaceTheme.typography.body, color = ZetilaceTheme.colors.textPrimary)
        Text(
            text = countText(R.plurals.media_count, folder.files.size),
            style = ZetilaceTheme.typography.caption,
            color = ZetilaceTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun LockedCell(file: LockedFile, isSelecting: Boolean, isSelected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    var isMissing by remember(file) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(ZetilaceTheme.colors.surfaceSubtle)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = file.name
                if (isSelecting) selected = isSelected
            },
        contentAlignment = Alignment.Center,
    ) {
        // A thumbnail of a video would need the whole video first.
        if (isMissing || file.kind == MediaKind.Video) {
            Icon(
                imageVector = if (isMissing) ZetilaceIcons.MissingImage else ZetilaceIcons.Play,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = ZetilaceTheme.colors.textSecondary,
            )
        } else {
            AsyncImage(
                model = remember(file, context) {
                    ImageRequest.Builder(context).data(file).size(ThumbSize.Small.px).build()
                },
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = if (isSelected) SELECTED_SCALE else 1f
                    scaleY = scaleX
                },
                onError = { isMissing = true },
                contentScale = ContentScale.Crop,
            )
        }
        if (isSelecting) SelectionMark(isSelected, Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

@Composable
private fun ReadFailure(model: LockedViewModel) {
    val context = LocalContext.current
    val text = stringResource(R.string.locked_failed)
    if (!model.hasFailed) return
    LaunchedEffect(Unit) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        model.onFailureShown()
    }
}

private val CellWidth = 110.dp
private const val SELECTED_SCALE = 0.88f
