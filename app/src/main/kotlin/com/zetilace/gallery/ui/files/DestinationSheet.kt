package com.zetilace.gallery.ui.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.data.AlbumEntry
import com.zetilace.gallery.data.AlbumsContent
import com.zetilace.gallery.ui.albums.AlbumCover
import com.zetilace.gallery.ui.albums.StorageHeader
import com.zetilace.gallery.ui.components.PrimaryButton
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** Asks for the folder to copy or move to. Slides away once [step] is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DestinationSheet(
    step: FilesStep.Pick?,
    content: AlbumsContent?,
    onNewFolder: (onCreated: (AlbumEntry) -> Unit) -> Unit,
    onChoose: (target: AlbumEntry, storage: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableStateOf(step) }
    if (step != null && shown != step) shown = step
    val pick = shown ?: return
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    LaunchedEffect(step == null) {
        if (step == null) {
            sheet.hide()
            shown = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = ZetilaceTheme.colors.surface,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.union(WindowInsets.ime) },
    ) {
        // Not kept for the next time, because the sheet leaves the composition in between.
        var search by remember { mutableStateOf("") }
        var target by remember { mutableStateOf<AlbumEntry?>(null) }
        Column(Modifier.fillMaxSize()) {
            Text(
                text = stringResource(
                    if (pick.action == FileAction.Copy) R.string.files_copy_title else R.string.files_move_title,
                ),
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
                style = ZetilaceTheme.typography.sectionTitle,
                color = ZetilaceTheme.colors.textPrimary,
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.files_search)) },
                leadingIcon = { Icon(ZetilaceIcons.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Folders(
                content = content,
                search = search.trim(),
                target = target,
                onNewFolder = {
                    onNewFolder { created ->
                        search = ""
                        target = created
                    }
                },
                onPick = { target = it },
                modifier = Modifier.weight(1f),
            )
            val folder = target
            PrimaryButton(
                text = confirmText(pick, folder),
                onClick = {
                    if (folder != null) {
                        val storage = content?.storages?.find { it.volume == folder.folder.volume }
                        onChoose(folder, storage?.label ?: folder.name)
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                isEnabled = folder != null && step != null && !pick.isWorking,
            )
        }
    }
}

@Composable
private fun confirmText(pick: FilesStep.Pick, target: AlbumEntry?): String = when {
    pick.isWorking -> stringResource(R.string.files_checking)
    target == null -> stringResource(R.string.files_no_target)
    pick.action == FileAction.Copy -> countText(R.plurals.files_copy_to, pick.count, target.name)
    else -> countText(R.plurals.files_move_to, pick.count, target.name)
}

@Composable
private fun Folders(
    content: AlbumsContent?,
    search: String,
    target: AlbumEntry?,
    onNewFolder: () -> Unit,
    onPick: (AlbumEntry) -> Unit,
    modifier: Modifier,
) {
    val found = remember(content, search) {
        content?.storages.orEmpty().map { storage ->
            storage.copy(albums = storage.albums.filter { it.name.contains(search, ignoreCase = true) })
        }
    }
    LazyColumn(modifier.fillMaxWidth()) {
        if (search.isEmpty()) {
            item(key = "new", contentType = "new") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onNewFolder)
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ZetilaceIcons.Add,
                        contentDescription = null,
                        modifier = Modifier.padding(12.dp).size(24.dp),
                        tint = ZetilaceTheme.colors.accent,
                    )
                    Text(
                        text = stringResource(R.string.folder_new),
                        modifier = Modifier.padding(start = 12.dp),
                        style = ZetilaceTheme.typography.body,
                        color = ZetilaceTheme.colors.accent,
                    )
                }
            }
            val recent = content?.recent.orEmpty()
            if (recent.isNotEmpty()) {
                item(key = "recent", contentType = "header") {
                    Text(
                        text = stringResource(R.string.files_recent),
                        modifier = Modifier
                            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp)
                            .semantics { heading() },
                        style = ZetilaceTheme.typography.sectionTitle,
                        color = ZetilaceTheme.colors.textPrimary,
                    )
                }
                items(recent, key = { "recent ${it.path}" }, contentType = { "folder" }) { folder ->
                    FolderRow(folder, folder.folder == target?.folder) { onPick(folder) }
                }
            }
        }
        for (storage in found) {
            if (storage.albums.isEmpty() && search.isNotEmpty()) continue
            item(key = storage.volume, contentType = "storage") {
                StorageHeader(storage, Modifier.padding(horizontal = 8.dp))
            }
            items(storage.albums, key = { it.path }, contentType = { "folder" }) { folder ->
                FolderRow(folder, folder.folder == target?.folder) { onPick(folder) }
            }
        }
        if (search.isNotEmpty() && found.all { it.albums.isEmpty() }) {
            item(key = "none", contentType = "text") {
                Text(
                    text = stringResource(R.string.files_none_found),
                    modifier = Modifier.padding(16.dp),
                    style = ZetilaceTheme.typography.body,
                    color = ZetilaceTheme.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun FolderRow(folder: AlbumEntry, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumCover(folder.cover, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = folder.name,
                style = ZetilaceTheme.typography.body,
                color = ZetilaceTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Tells folders with the same name apart.
            Text(
                text = countText(R.plurals.media_count, folder.count) +
                    if (folder.folder.path.isEmpty()) "" else " · ${folder.folder.path}",
                style = ZetilaceTheme.typography.caption,
                color = ZetilaceTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isSelected) {
            Icon(ZetilaceIcons.Check, contentDescription = null, tint = ZetilaceTheme.colors.accent)
        }
    }
}
