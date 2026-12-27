package com.zetilace.gallery.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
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
import com.zetilace.gallery.ui.permission.AccessNotice
import com.zetilace.gallery.ui.permission.AccessRequester
import com.zetilace.gallery.ui.theme.ZetilaceTheme

@Composable
internal fun LibraryScreen(
    state: LibraryUiState,
    requester: AccessRequester,
    gridState: LibraryGridState,
    bottomPadding: Dp,
    onRetry: () -> Unit,
    onWidthChange: (Float) -> Unit,
) {
    val title = stringResource(R.string.library_title)
    // Measured in every state, so that the grid is laid out for this screen from the start.
    val density = LocalDensity.current
    Spacer(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .onSizeChanged { onWidthChange(it.width / density.density) },
    )
    when (state) {
        // Both take the whole screen, see HomeScreen.
        LibraryUiState.NeedsAccess, LibraryUiState.Unsupported -> Unit
        LibraryUiState.Loading -> LoadingGrid(title)
        LibraryUiState.Failed -> MessagePane(title, stringResource(R.string.library_failed), bottomPadding) {
            PrimaryButton(stringResource(R.string.retry), onRetry)
        }
        is LibraryUiState.Empty -> MessagePane(title, stringResource(R.string.library_empty), bottomPadding) {
            AccessNotice(state.access, requester)
        }
        is LibraryUiState.Content ->
            LibraryGridPane(state.grid, state.access, requester, gridState, bottomPadding)
    }
}

/** Empty squares where the photos will be. */
@Composable
private fun LoadingGrid(title: String) {
    val description = stringResource(R.string.library_loading)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .clipToBounds()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            )
            .semantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = ZetilaceTheme.typography.screenTitle,
            color = ZetilaceTheme.colors.textPrimary,
        )
        repeat(8) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(3) {
                    Box(Modifier.weight(1f).aspectRatio(1f).background(ZetilaceTheme.colors.surfaceSubtle))
                }
            }
        }
    }
}
