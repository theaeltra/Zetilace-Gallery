package com.zetilace.gallery.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.MediaFilter
import com.zetilace.gallery.core.SortBy
import com.zetilace.gallery.data.AlbumOrder
import com.zetilace.gallery.data.FAVORITES
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.SHARE_LIMIT
import com.zetilace.gallery.data.Settings
import com.zetilace.gallery.data.SettingsStore
import com.zetilace.gallery.data.canRename
import com.zetilace.gallery.data.shareMedia
import com.zetilace.gallery.ui.albums.AlbumOrderItems
import com.zetilace.gallery.ui.albums.AlbumsScreen
import com.zetilace.gallery.ui.albums.AlbumsViewModel
import com.zetilace.gallery.ui.albums.HiddenAlbumsScreen
import com.zetilace.gallery.ui.components.MenuItem
import com.zetilace.gallery.ui.components.MenuTitle
import com.zetilace.gallery.ui.components.MessagePane
import com.zetilace.gallery.ui.components.MoreMenu
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.edit.EditScreen
import com.zetilace.gallery.ui.edit.EditViewModel
import com.zetilace.gallery.ui.files.CardDialog
import com.zetilace.gallery.ui.files.ConflictDialog
import com.zetilace.gallery.ui.files.DestinationSheet
import com.zetilace.gallery.ui.files.FilesStep
import com.zetilace.gallery.ui.files.FilesViewModel
import com.zetilace.gallery.ui.files.FolderDialog
import com.zetilace.gallery.ui.files.JobCards
import com.zetilace.gallery.ui.files.ProblemDialog
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.library.GridMenu
import com.zetilace.gallery.ui.library.LibraryScreen
import com.zetilace.gallery.ui.library.LibraryUiState
import com.zetilace.gallery.ui.library.LibraryViewModel
import com.zetilace.gallery.ui.library.LibraryViewer
import com.zetilace.gallery.ui.library.MediaRef
import com.zetilace.gallery.ui.library.SelectionState
import com.zetilace.gallery.ui.library.columnOptions
import com.zetilace.gallery.ui.library.rememberLibraryGridState
import com.zetilace.gallery.ui.locked.LockedScreen
import com.zetilace.gallery.ui.locked.LockedViewModel
import com.zetilace.gallery.ui.permission.PermissionScreen
import com.zetilace.gallery.ui.permission.rememberAccessRequester
import com.zetilace.gallery.ui.search.SearchScreen
import com.zetilace.gallery.ui.settings.SettingsScreen
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import com.zetilace.gallery.ui.trash.DeleteDialog
import com.zetilace.gallery.ui.trash.TrashScreen
import com.zetilace.gallery.ui.trash.TrashViewModel
import com.zetilace.gallery.ui.viewer.SingleItem
import com.zetilace.gallery.ui.viewer.ViewerScreen
import com.zetilace.gallery.ui.viewer.ViewerState
import kotlinx.coroutines.launch

private enum class Tab(@param:StringRes val title: Int, val icon: ImageVector) {
    Library(R.string.library_title, ZetilaceIcons.Library),
    Albums(R.string.albums_title, ZetilaceIcons.Albums),
    Search(R.string.search_title, ZetilaceIcons.Search),
}

/** Opened from the albums. */
private enum class Page { Trash, Hidden, Settings, Locked }

private val BarShape = RoundedCornerShape(28.dp)
private val ButtonShape = RoundedCornerShape(24.dp)

@Composable
fun HomeScreen(
    library: LibraryViewModel,
    albums: AlbumsViewModel,
    files: FilesViewModel,
    trash: TrashViewModel,
    locked: LockedViewModel,
    edit: EditViewModel,
    store: SettingsStore,
) {
    val settings by store.settings.collectAsStateWithLifecycle()
    val filter by library.filter.collectAsStateWithLifecycle()
    val albumFilter by library.albumFilter.collectAsStateWithLifecycle()
    val libraryState by library.state.collectAsStateWithLifecycle()
    val album by library.album.collectAsStateWithLifecycle()
    val found by library.found.collectAsStateWithLifecycle()
    val albumsContent by albums.content.collectAsStateWithLifecycle()
    LifecycleResumeEffect(library) {
        library.refreshZone()
        onPauseOrDispose {}
    }

    val requester = rememberAccessRequester()
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    val libraryGrid = rememberLibraryGridState()
    val foundGrid = rememberLibraryGridState()
    val albumList = rememberLazyGridState()
    val hiddenList = rememberLazyGridState()
    val albumGrid = album?.let { key(it.folder) { rememberLibraryGridState() } }
    val insets = stableInsets.asPaddingValues()

    when (libraryState) {
        LibraryUiState.NeedsAccess -> return PermissionScreen(requester)
        LibraryUiState.Unsupported -> return MessagePane(
            title = stringResource(R.string.app_name),
            text = stringResource(R.string.library_unsupported),
            bottomPadding = insets.calculateBottomPadding(),
        )
        else -> Unit
    }

    var openedPage by rememberSaveable { mutableStateOf<Page?>(null) }
    // A hidden album covers the list it was opened from.
    val page = openedPage.takeIf { tab == Tab.Albums && (it != Page.Hidden || album == null) }
    val inTrash = page == Page.Trash
    // The grid on screen, if there is one.
    val shown = when {
        tab == Tab.Library -> libraryState
        tab == Tab.Search -> found
        page != null -> null
        else -> album?.library
    }
    val shownGrid = when (tab) {
        Tab.Library -> libraryGrid
        Tab.Search -> foundGrid
        Tab.Albums -> albumGrid
    }
    val selection = when (tab) {
        Tab.Library -> library.selection
        Tab.Search -> library.searchSelection
        Tab.Albums -> library.albumSelection
    }
    val isSelecting = selection.isActive && shown is LibraryUiState.Content
    val canChange = when (val state = libraryState) {
        is LibraryUiState.Content -> state.access == MediaAccess.Full
        is LibraryUiState.Empty -> state.access == MediaAccess.Full
        else -> false
    }
    val pick = { action: FileAction, media: Map<String, LongArray> ->
        if (canChange) files.pick(action, media) else requester.allowAll()
    }

    val delete = { media: Map<String, LongArray> -> if (canChange) files.trash(media) else requester.allowAll() }

    BackHandler(enabled = isSelecting || tab != Tab.Library) {
        when {
            isSelecting -> selection.clear()
            inTrash && trash.selected.isNotEmpty() -> trash.clear()
            page == Page.Locked && locked.isSelecting -> locked.clear()
            page == Page.Locked && locked.opened != null -> locked.close()
            page == Page.Locked -> openedPage = Page.Settings
            page != null -> openedPage = null
            tab == Tab.Albums && album != null -> library.openAlbum(null)
            else -> tab = Tab.Library
        }
    }
    AfterStart(files.started) {
        library.selection.clear()
        library.albumSelection.clear()
        library.searchSelection.clear()
        trash.clear()
        locked.clear()
    }
    // Root was refused, or the app was restarted, which must not ask for root by itself.
    if (page == Page.Locked && locked.folders == null && !locked.isLoading) {
        SideEffect { openedPage = Page.Settings }
    }
    if (page != Page.Locked) LaunchedEffect(Unit) { locked.leave() }

    var viewed by rememberSaveable { mutableStateOf<MediaRef?>(null) }
    var isFresh by remember { mutableStateOf(false) }
    val isViewing = viewed != null && shown is LibraryUiState.Content || locked.viewed != null
    val open = { volume: String, id: Long ->
        isFresh = true
        viewed = MediaRef(volume, id)
    }
    val setWidth = { width: Float -> library.setColumnOptions(columnOptions(width)) }

    SaveFailure(library)

    val chosen = settings ?: Settings()
    val sort = { sortBy: SortBy, isDescending: Boolean ->
        store.change { it.copy(sortBy = sortBy, isDescending = isDescending) }
    }
    val openTrash: () -> Unit = { if (canChange) openedPage = Page.Trash else requester.allowAll() }
    val focus = LocalFocusManager.current
    val nothingFiltered = stringResource(R.string.filter_empty)
    val context = LocalContext.current
    val hiddenDone = stringResource(R.string.album_hidden_done)
    val hidden = albumsContent?.albums?.filter { it.isHidden }?.toList().orEmpty()

    val content = @Composable { bottomPadding: Dp ->
        val opened = album
        if (tab == Tab.Library) {
            LibraryScreen(
                state = libraryState,
                requester = requester,
                gridState = libraryGrid,
                selection = library.selection,
                bottomPadding = bottomPadding,
                onRetry = library::retry,
                onWidthChange = setWidth,
                onFavorite = library::setFavorites,
                onOpen = open,
                emptyText = if (filter == MediaFilter.All) stringResource(R.string.library_empty) else nothingFiltered,
                actions = {
                    GridMenu(filter, chosen, library::setFilter, sort)
                },
            )
        } else if (tab == Tab.Search) {
            SearchScreen(library.searchText, foundGrid, library::search) {
                LibraryScreen(
                    state = found ?: LibraryUiState.Loading,
                    requester = requester,
                    gridState = foundGrid,
                    selection = library.searchSelection,
                    bottomPadding = bottomPadding,
                    onRetry = library::retry,
                    onWidthChange = setWidth,
                    onFavorite = library::setFavorites,
                    onOpen = { volume, id ->
                        focus.clearFocus()
                        open(volume, id)
                    },
                    title = stringResource(R.string.search_results),
                    emptyText = stringResource(R.string.search_none),
                    topInset = 0.dp,
                )
            }
        } else if (inTrash) {
            val trashed by trash.files.collectAsStateWithLifecycle()
            TrashScreen(
                files = trashed,
                selected = trash.selected,
                bottomPadding = bottomPadding,
                onToggle = trash::toggle,
                onSelectAll = trash::selectAll,
                onClear = trash::clear,
                onEmpty = { trash.askToDelete(trashed.orEmpty()) },
                onBack = { openedPage = null },
            )
        } else if (page == Page.Hidden) {
            HiddenAlbumsScreen(
                albums = hidden,
                state = hiddenList,
                bottomPadding = bottomPadding,
                onBack = { openedPage = null },
                onOpen = library::openAlbum,
            )
        } else if (page == Page.Settings) {
            SettingsScreen(
                settings = chosen,
                store = store,
                hidden = hidden,
                bottomPadding = bottomPadding,
                onShow = { library.setHidden(it, false) },
                onTrash = openTrash,
                locked = locked,
                onLocked = {
                    locked.load()
                    openedPage = Page.Locked
                },
                onBack = { openedPage = null },
            )
        } else if (page == Page.Locked) {
            LockedScreen(
                model = locked,
                bottomPadding = bottomPadding,
                onBack = { openedPage = Page.Settings },
            )
        } else if (opened == null || albumGrid == null) {
            AlbumsScreen(
                content = albumsContent,
                state = albumList,
                bottomPadding = bottomPadding,
                actions = {
                    AlbumsMenu(
                        order = chosen.albumOrder,
                        onOrder = { order -> store.change { it.copy(albumOrder = order) } },
                        onTrash = openTrash,
                        onHidden = { openedPage = Page.Hidden },
                        onSettings = { openedPage = Page.Settings },
                    )
                },
                onNewFolder = {
                    if (canChange) albums.askForNewFolder { library.openAlbum(it.folder) } else requester.allowAll()
                },
                onOpen = library::openAlbum,
            )
        } else {
            val folder = opened.folder
            val isFavorites = folder == FAVORITES
            val entry = albumsContent?.albums?.find { it.folder == folder }
            LibraryScreen(
                state = opened.library,
                requester = requester,
                gridState = albumGrid,
                selection = library.albumSelection,
                bottomPadding = bottomPadding,
                onRetry = library::retry,
                onWidthChange = setWidth,
                onFavorite = library::setFavorites,
                onOpen = open,
                title = if (isFavorites) stringResource(R.string.filter_favorites) else entry?.name ?: folder.name,
                emptyText = when {
                    isFavorites -> stringResource(R.string.favorites_empty)
                    albumFilter == MediaFilter.All -> stringResource(R.string.album_empty)
                    else -> nothingFiltered
                },
                onBack = { library.openAlbum(null) },
                actions = {
                    val choice = albumFilter.takeUnless { isFavorites }
                    GridMenu(choice, chosen, library::setAlbumFilter, sort) { close ->
                        if (entry != null) {
                            MenuItem(if (entry.isPinned) R.string.album_unpin else R.string.album_pin) {
                                close()
                                library.setPinned(folder, !entry.isPinned)
                            }
                            MenuItem(if (entry.isHidden) R.string.album_unhide else R.string.album_hide) {
                                close()
                                if (entry.isHidden) {
                                    library.setHidden(folder, false)
                                } else {
                                    library.setHidden(folder, true) {
                                        library.openAlbum(null)
                                        Toast.makeText(context, hiddenDone, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                        if (canChange && canRename(folder)) {
                            MenuItem(R.string.folder_rename) {
                                close()
                                albums.askForNewName(folder) { library.onAlbumRenamed(folder, it) }
                            }
                        }
                    }
                },
            )
        }
    }
    val copiesLocked = page == Page.Locked && locked.selected.isNotEmpty() && locked.progress == null
    val hasActions = isSelecting || copiesLocked || inTrash && trash.selected.isNotEmpty()
    val actions = @Composable {
        if (isSelecting) {
            SelectionActions(selection, pick, delete)
        } else if (copiesLocked) {
            ActionButton(ZetilaceIcons.Copy, R.string.action_copy, isEnabled = true) {
                if (canChange) locked.readSelected(files::pickFiles) else requester.allowAll()
            }
        } else {
            ActionButton(ZetilaceIcons.Restore, R.string.trash_restore, isEnabled = true) {
                files.restore(trash.selectedFiles())
            }
            ActionButton(ZetilaceIcons.Trash, R.string.trash_delete, isEnabled = true) {
                trash.askToDelete(trash.selectedFiles())
            }
        }
    }
    val openTab = { new: Tab ->
        // A second tap leads back to all albums.
        if (tab == Tab.Albums && new == tab) {
            library.openAlbum(null)
            openedPage = null
        }
        tab = new
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp
        var barHeight by remember { mutableIntStateOf(0) }
        val bottomPadding =
            if (isWide) insets.calculateBottomPadding() else with(LocalDensity.current) { barHeight.toDp() }
        Box(
            Modifier
                .fillMaxSize()
                .background(ZetilaceTheme.colors.background)
                .then(if (isViewing) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            if (isWide) {
                Row(Modifier.fillMaxSize()) {
                    val start = stableInsets.only(WindowInsetsSides.Start)
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                stableInsets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                            )
                            .padding(8.dp)
                            .then(if (hasActions) Modifier else Modifier.selectableGroup()),
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    ) {
                        if (hasActions) actions() else Tab.entries.forEach { TabButton(it, it == tab, openTab) }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(start)) { content(bottomPadding) }
                }
            } else {
                content(bottomPadding)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { barHeight = it.height }
                        .windowInsetsPadding(
                            stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .then(if (hasActions) Modifier else Modifier.selectableGroup()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(BarShape)
                            .background(ZetilaceTheme.colors.surface.copy(alpha = 0.92f))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (hasActions) {
                            actions()
                        } else {
                            TabButton(Tab.Library, tab == Tab.Library, openTab)
                            TabButton(Tab.Albums, tab == Tab.Albums, openTab)
                        }
                    }
                    if (!hasActions) SearchButton(tab == Tab.Search) { openTab(Tab.Search) }
                }
            }
        }
        locked.viewed?.let { item ->
            key(item) {
                ViewerScreen(
                    items = { SingleItem(item) },
                    state = remember { ViewerState(PagerState { 1 }, isOpen = true) },
                    cellOf = { null },
                    onClosed = locked::closeViewer,
                    skipSeconds = (settings ?: Settings()).skipSeconds,
                    autoPlay = true,
                )
            }
        }
        val isEditing = edit.state != null
        viewed?.let { opened ->
            if (isEditing || shown !is LibraryUiState.Content || shownGrid == null) return@let
            LibraryViewer(
                grid = shown.grid,
                gridState = shownGrid,
                opened = opened,
                isFresh = isFresh,
                autoPlay = settings?.autoPlay == true,
                skipSeconds = (settings ?: Settings()).skipSeconds,
                onShow = { viewed = it },
                onFiles = { action, ref -> pick(action, mapOf(ref.volume to longArrayOf(ref.id))) },
                onFavorite = { ref, on -> library.setFavorites(mapOf(ref.volume to longArrayOf(ref.id)), on) },
                onDelete = { ref -> delete(mapOf(ref.volume to longArrayOf(ref.id))) },
                onEdit = { ref ->
                    if (canChange) {
                        // The viewer is back at once afterwards.
                        isFresh = false
                        edit.open(ref.volume, ref.id)
                    } else {
                        requester.allowAll()
                    }
                },
                onClosed = { viewed = null },
            )
        }
        val running by files.running.collectAsStateWithLifecycle()
        val summaries by files.summaries.collectAsStateWithLifecycle()
        JobCards(
            running = running,
            summaries = summaries,
            onCancel = files::cancelJob,
            onUndo = files::undo,
            onDismiss = files::dismissSummary,
            modifier = Modifier
                .align(if (isViewing) Alignment.TopCenter else Alignment.BottomCenter)
                .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal))
                .padding(
                    // Below the bar of the viewer.
                    top = if (isViewing) insets.calculateTopPadding() + 56.dp else 0.dp,
                    bottom = if (isViewing) 0.dp else bottomPadding + 8.dp,
                ),
        )
        EditScreen(edit, files::keep)
    }
    if (shown is LibraryUiState.Empty) SideEffect { viewed = null }

    val step = files.step
    DestinationSheet(
        step = step as? FilesStep.Pick,
        content = albumsContent,
        onNewFolder = { onCreated -> albums.askForNewFolder(onCreated) },
        onChoose = files::choose,
        onDismiss = files::dismiss,
    )
    when (step) {
        is FilesStep.Conflicts -> ConflictDialog(step, files::resolve, files::dismiss)
        is FilesStep.Problem -> ProblemDialog(step, files::dismiss)
        is FilesStep.Pick, null -> Unit
    }
    // Last, because it can be opened from the sheet.
    albums.edit?.let { FolderDialog(it, albums::create, albums::rename, albums::dismissEdit) }
    trash.toDelete?.let { doomed ->
        DeleteDialog(
            count = doomed.size,
            onDelete = {
                trash.dismissDelete()
                files.delete(doomed)
            },
            onDismiss = trash::dismissDelete,
        )
    }
    CardDialog(files.cardAccess)
}

@Composable
private fun SaveFailure(library: LibraryViewModel) {
    val context = LocalContext.current
    val text = stringResource(R.string.mark_failed)
    if (!library.hasFailed) return
    LaunchedEffect(Unit) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        library.onFailureShown()
    }
}

@Composable
private fun AlbumsMenu(
    order: AlbumOrder,
    onOrder: (AlbumOrder) -> Unit,
    onTrash: () -> Unit,
    onHidden: () -> Unit,
    onSettings: () -> Unit,
) = MoreMenu { close ->
    MenuItem(R.string.trash_title) {
        close()
        onTrash()
    }
    MenuItem(R.string.settings_hidden) {
        close()
        onHidden()
    }
    MenuItem(R.string.settings_title) {
        close()
        onSettings()
    }
    MenuTitle(R.string.sort_title)
    AlbumOrderItems(order, close, onOrder)
}

/** Calls [onStarted] whenever [started] goes up, and asks once whether progress may be shown as a notification. */
@Composable
private fun AfterStart(started: Int, onStarted: () -> Unit) {
    val context = LocalContext.current
    // Kept when the screen is turned, which must not count as another start.
    var seen by rememberSaveable { mutableIntStateOf(0) }
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(started) {
        if (started == seen) return@LaunchedEffect
        seen = started
        if (started == 0) return@LaunchedEffect
        onStarted()
        if (Build.VERSION.SDK_INT < 33 || wasAsked) return@LaunchedEffect
        wasAsked = true
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(permission)
        }
    }
}

@Composable
private fun SelectionActions(
    selection: SelectionState,
    onFiles: (FileAction, Map<String, LongArray>) -> Unit,
    onDelete: (Map<String, LongArray>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEnabled = selection.count > 0
    val tooMany = stringResource(R.string.share_limit, SHARE_LIMIT)
    ActionButton(ZetilaceIcons.Share, R.string.viewer_share, isEnabled) {
        if (selection.count > SHARE_LIMIT) {
            Toast.makeText(context, tooMany, Toast.LENGTH_LONG).show()
        } else {
            scope.launch { shareMedia(context, selection.uris()) }
        }
    }
    ActionButton(ZetilaceIcons.Copy, R.string.action_copy, isEnabled) { onFiles(FileAction.Copy, selection.media()) }
    ActionButton(ZetilaceIcons.Move, R.string.action_move, isEnabled) { onFiles(FileAction.Move, selection.media()) }
    ActionButton(ZetilaceIcons.Trash, R.string.action_delete, isEnabled) { onDelete(selection.media()) }
}

@Composable
private fun ActionButton(icon: ImageVector, @StringRes label: Int, isEnabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(ButtonShape)
            .clickable(enabled = isEnabled, role = Role.Button, onClick = onClick)
            .alpha(if (isEnabled) 1f else 0.4f)
            .widthIn(min = 72.dp)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(24.dp), tint = ZetilaceTheme.colors.textPrimary)
        Text(
            text = stringResource(label),
            style = ZetilaceTheme.typography.caption,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun SearchButton(isSelected: Boolean, onClick: () -> Unit) {
    val colors = ZetilaceTheme.colors
    val label = stringResource(R.string.search_title)
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(if (isSelected) colors.surfaceSubtle else colors.surface.copy(alpha = 0.92f))
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = ZetilaceIcons.Search,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = if (isSelected) colors.accent else colors.textPrimary,
        )
    }
}

@Composable
private fun TabButton(tab: Tab, isSelected: Boolean, onClick: (Tab) -> Unit) {
    val colors = ZetilaceTheme.colors
    Column(
        modifier = Modifier
            .clip(ButtonShape)
            .background(if (isSelected) colors.surfaceSubtle else colors.surface.copy(alpha = 0f))
            .selectable(selected = isSelected, role = Role.Tab) { onClick(tab) }
            .widthIn(min = 96.dp)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = if (isSelected) colors.accent else colors.textPrimary,
        )
        Text(
            text = stringResource(tab.title),
            style = ZetilaceTheme.typography.caption,
            color = colors.textPrimary,
            maxLines = 1,
        )
    }
}
