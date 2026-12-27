package com.zetilace.gallery.ui.home

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.components.MessagePane
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.library.LibraryScreen
import com.zetilace.gallery.ui.library.LibraryUiState
import com.zetilace.gallery.ui.library.LibraryViewModel
import com.zetilace.gallery.ui.library.LibraryViewer
import com.zetilace.gallery.ui.library.MediaRef
import com.zetilace.gallery.ui.library.columnOptions
import com.zetilace.gallery.ui.library.rememberLibraryGridState
import com.zetilace.gallery.ui.permission.AccessRequester
import com.zetilace.gallery.ui.permission.PermissionScreen
import com.zetilace.gallery.ui.permission.rememberAccessRequester
import com.zetilace.gallery.ui.theme.ZetilaceTheme

private enum class Tab(@param:StringRes val title: Int, val icon: ImageVector) {
    Library(R.string.library_title, ZetilaceIcons.Library),
    Albums(R.string.albums_title, ZetilaceIcons.Albums),
}

private val BarShape = RoundedCornerShape(28.dp)

@Composable
fun HomeRoute(library: LibraryViewModel) {
    val state by library.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(library) {
        library.refreshZone()
        onPauseOrDispose {}
    }
    HomeScreen(
        library = state,
        requester = rememberAccessRequester(),
        onRetry = library::retry,
        onWidthChange = { library.setColumnOptions(columnOptions(it)) },
    )
}

@Composable
fun HomeScreen(
    library: LibraryUiState,
    requester: AccessRequester,
    onRetry: () -> Unit,
    onWidthChange: (Float) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    val gridState = rememberLibraryGridState()
    val bottomInset = stableInsets.asPaddingValues().calculateBottomPadding()

    when (library) {
        LibraryUiState.NeedsAccess -> return PermissionScreen(requester)
        LibraryUiState.Unsupported -> return MessagePane(
            title = stringResource(R.string.app_name),
            text = stringResource(R.string.library_unsupported),
            bottomPadding = bottomInset,
        )
        else -> Unit
    }
    BackHandler(enabled = tab != Tab.Library) { tab = Tab.Library }

    var viewed by rememberSaveable { mutableStateOf<MediaRef?>(null) }
    var isFresh by remember { mutableStateOf(false) }
    val isViewing = viewed != null && library is LibraryUiState.Content

    val content = @Composable { bottomPadding: Dp ->
        when (tab) {
            Tab.Library ->
                LibraryScreen(library, requester, gridState, bottomPadding, onRetry, onWidthChange) { volume, id ->
                    isFresh = true
                    viewed = MediaRef(volume, id)
                }
            Tab.Albums -> MessagePane(
                title = stringResource(R.string.albums_title),
                text = stringResource(R.string.albums_coming),
                bottomPadding = bottomPadding,
            )
        }
    }
    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(ZetilaceTheme.colors.background)
                .then(if (isViewing) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            if (maxWidth >= 840.dp) {
                Row(Modifier.fillMaxSize()) {
                    val start = stableInsets.only(WindowInsetsSides.Start)
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                stableInsets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                            )
                            .padding(8.dp)
                            .selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    ) {
                        Tab.entries.forEach { TabButton(it, it == tab) { tab = it } }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(start)) { content(bottomInset) }
                }
            } else {
                var barHeight by remember { mutableIntStateOf(0) }
                content(with(LocalDensity.current) { barHeight.toDp() })
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { barHeight = it.height }
                        .windowInsetsPadding(
                            stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(BarShape)
                        .background(ZetilaceTheme.colors.surface.copy(alpha = 0.92f))
                        .padding(4.dp)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Tab.entries.forEach { TabButton(it, it == tab) { tab = it } }
                }
            }
        }
        viewed?.let { opened ->
            if (library !is LibraryUiState.Content) return@let
            LibraryViewer(
                grid = library.grid,
                gridState = gridState,
                opened = opened,
                isFresh = isFresh,
                onShow = { viewed = it },
                onClosed = { viewed = null },
            )
        }
    }
    if (library is LibraryUiState.Empty) SideEffect { viewed = null }
}

@Composable
private fun TabButton(tab: Tab, isSelected: Boolean, onClick: () -> Unit) {
    val colors = ZetilaceTheme.colors
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(if (isSelected) colors.surfaceSubtle else colors.surface.copy(alpha = 0f))
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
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
