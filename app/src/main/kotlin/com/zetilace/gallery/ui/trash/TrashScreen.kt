package com.zetilace.gallery.ui.trash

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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zetilace.gallery.R
import com.zetilace.gallery.core.TRASH_DAYS
import com.zetilace.gallery.core.TrashedFile
import com.zetilace.gallery.data.fileThumbRequest
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.MenuItem
import com.zetilace.gallery.ui.components.MessagePane
import com.zetilace.gallery.ui.components.MoreMenu
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.files.DialogButton
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.library.SelectionMark
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** [files] is null while they are loading. [selected] holds paths. */
@Composable
internal fun TrashScreen(
    files: List<TrashedFile>?,
    selected: Set<String>,
    bottomPadding: Dp,
    onToggle: (TrashedFile) -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onEmpty: () -> Unit,
    onBack: () -> Unit,
) {
    val title = stringResource(R.string.trash_title)
    if (files.isNullOrEmpty()) {
        return MessagePane(
            title = title,
            text = stringResource(if (files == null) R.string.library_loading else R.string.trash_empty),
            bottomPadding = bottomPadding,
            onBack = onBack,
        )
    }
    val now = remember(files) { System.currentTimeMillis() }
    Column(
        Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
    ) {
        if (selected.isEmpty()) {
            ScreenTitle(title, onBack) {
                MoreMenu { close ->
                    MenuItem(R.string.select_all) {
                        close()
                        onSelectAll()
                    }
                    MenuItem(R.string.trash_empty_all) {
                        close()
                        onEmpty()
                    }
                }
            }
        } else {
            ScreenTitle(countText(R.plurals.selected_count, selected.size), start = 16.dp) {
                BarButton(ZetilaceIcons.Select, R.string.select_all, onSelectAll)
                BarButton(ZetilaceIcons.Close, R.string.select_cancel, onClear)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CellWidth),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp + bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "note", span = { GridItemSpan(maxLineSpan) }, contentType = "text") {
                Text(
                    text = stringResource(R.string.trash_note),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = ZetilaceTheme.typography.body,
                    color = ZetilaceTheme.colors.textSecondary,
                )
            }
            items(files, key = { it.path }, contentType = { "file" }) { file ->
                TrashCell(file, file.path in selected, daysLeft(file.deletedMs, now)) { onToggle(file) }
            }
        }
    }
}

/** [daysLeft] is null if the file is not deleted automatically. */
@Composable
private fun TrashCell(file: TrashedFile, isSelected: Boolean, daysLeft: Int?, onClick: () -> Unit) {
    val context = LocalContext.current
    var isMissing by remember(file) { mutableStateOf(false) }
    val left = if (daysLeft == null) "" else countText(R.plurals.trash_days_left, daysLeft)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = file.name
                selected = isSelected
            },
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(ZetilaceTheme.colors.surfaceSubtle),
            contentAlignment = Alignment.Center,
        ) {
            if (isMissing) {
                Icon(
                    imageVector = ZetilaceIcons.MissingImage,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = ZetilaceTheme.colors.textSecondary,
                )
            } else {
                AsyncImage(
                    model = remember(file, context) { fileThumbRequest(context, file) },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = if (isSelected) SELECTED_SCALE else 1f
                        scaleY = scaleX
                    },
                    onError = { isMissing = true },
                    contentScale = ContentScale.Crop,
                )
            }
            SelectionMark(isSelected, Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Text(
            text = left,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            style = ZetilaceTheme.typography.caption,
            color = ZetilaceTheme.colors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun DeleteDialog(count: Int, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            DialogButton(R.string.trash_delete, color = ZetilaceTheme.colors.danger, onClick = onDelete)
        },
        dismissButton = { DialogButton(R.string.cancel, onClick = onDismiss) },
        title = { Text(countText(R.plurals.trash_delete_title, count)) },
        text = { Text(stringResource(R.string.trash_delete_text)) },
    )
}

/** Rounded up. A clock that was set back must not promise more than the full time. */
internal fun daysLeft(deletedMs: Long?, nowMs: Long): Int? {
    if (deletedMs == null) return null
    val left = deletedMs + TRASH_DAYS * DAY_MS - nowMs
    return ((left + DAY_MS - 1) / DAY_MS).coerceIn(0, TRASH_DAYS.toLong()).toInt()
}

private val CellWidth = 110.dp
private const val SELECTED_SCALE = 0.88f
private const val DAY_MS = 24 * 60 * 60 * 1000L
