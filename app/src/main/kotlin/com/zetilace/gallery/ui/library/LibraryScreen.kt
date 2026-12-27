package com.zetilace.gallery.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.components.MessagePane
import com.zetilace.gallery.ui.components.PrimaryButton
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.permission.AccessNotice
import com.zetilace.gallery.ui.permission.AccessRequester
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** [topInset] is the space taken by the system above the screen. */
@Composable
internal fun LibraryScreen(
    state: LibraryUiState,
    requester: AccessRequester,
    gridState: LibraryGridState,
    selection: SelectionState,
    bottomPadding: Dp,
    onRetry: () -> Unit,
    onWidthChange: (Float) -> Unit,
    onFavorite: (ids: Map<String, LongArray>, on: Boolean) -> Unit,
    onOpen: (volume: String, id: Long) -> Unit,
    title: String = stringResource(R.string.library_title),
    emptyText: String = stringResource(R.string.library_empty),
    onBack: (() -> Unit)? = null,
    topInset: Dp = stableInsets.asPaddingValues().calculateTopPadding(),
    actions: @Composable RowScope.() -> Unit = {},
) {
    // Measured in every state, so that the grid is laid out for this screen from the start.
    val density = LocalDensity.current
    Spacer(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal))
            .onSizeChanged { onWidthChange(it.width / density.density) },
    )
    when (state) {
        // Both take the whole screen, see HomeScreen.
        LibraryUiState.NeedsAccess, LibraryUiState.Unsupported -> Unit
        LibraryUiState.Loading -> LoadingGrid(title, onBack)
        LibraryUiState.Failed -> MessagePane(
            title = title,
            text = stringResource(R.string.library_failed),
            bottomPadding = bottomPadding,
            onBack = onBack,
        ) {
            PrimaryButton(stringResource(R.string.retry), onRetry)
        }
        is LibraryUiState.Empty -> MessagePane(title, emptyText, bottomPadding, onBack, actions) {
            AccessNotice(state.access, requester)
        }
        is LibraryUiState.Content -> LibraryGridPane(
            latest = state.grid,
            access = state.access,
            requester = requester,
            state = gridState,
            selection = selection,
            topInset = topInset,
            bottomPadding = bottomPadding,
            title = title,
            onBack = onBack,
            actions = actions,
            onFavorite = onFavorite,
            onOpen = onOpen,
        )
    }
}

/** Empty squares where the photos will be. */
@Composable
private fun LoadingGrid(title: String, onBack: (() -> Unit)?) {
    val description = stringResource(R.string.library_loading)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .clipToBounds()
            .windowInsetsPadding(
                stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            )
            .semantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ScreenTitle(title, onBack)
        repeat(8) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(3) {
                    Box(Modifier.weight(1f).aspectRatio(1f).background(ZetilaceTheme.colors.surfaceSubtle))
                }
            }
        }
    }
}
