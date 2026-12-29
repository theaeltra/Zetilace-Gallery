package com.zetilace.gallery.ui.library

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.ui.viewer.LibraryItems
import com.zetilace.gallery.ui.viewer.ViewerScreen
import com.zetilace.gallery.ui.viewer.ViewerState
import java.io.Serializable
import kotlinx.coroutines.flow.first

data class MediaRef(val volume: String, val id: Long) : Serializable

/** Pages through [grid], starting at [opened]. [isFresh] is false when it was already open before. */
@Composable
fun LibraryViewer(
    grid: LibraryGrid,
    gridState: LibraryGridState,
    opened: MediaRef,
    isFresh: Boolean,
    autoPlay: Boolean,
    skipSeconds: Int,
    onShow: (MediaRef) -> Unit,
    onFiles: (FileAction, MediaRef) -> Unit,
    onFavorite: (MediaRef, Boolean) -> Unit,
    onDelete: (MediaRef) -> Unit,
    onEdit: (MediaRef) -> Unit,
    onClosed: () -> Unit,
) {
    val start = remember { grid.indexOf(opened.volume, opened.id) }
    if (start < 0) {
        LaunchedEffect(Unit) { onClosed() }
        return
    }

    val currentOpened by rememberUpdatedState(opened)
    val currentOnShow by rememberUpdatedState(onShow)
    // Changes together with the page below, so that the two always match. Not during a swipe, as
    // that would cut it short.
    var items by remember { mutableStateOf(LibraryItems(grid)) }
    val state = remember { ViewerState(PagerState(start) { items.size }, isOpen = !isFresh) }
    LaunchedEffect(state, grid) {
        val old = items.grid
        if (old === grid) return@LaunchedEffect
        snapshotFlow { state.pager.isScrollInProgress }.first { !it }
        val page = state.pager.currentPage
        val found = grid.find(old, page)
        items = LibraryItems(grid)
        state.pager.requestScrollToPage(if (found >= 0) found else page.coerceIn(0, grid.items.size - 1))
    }

    val barPx = with(LocalDensity.current) { CompactBarHeight.roundToPx() }
    LaunchedEffect(state, barPx) {
        snapshotFlow {
            if (state.isSkimming) null else items.grid.refAt(state.pager.settledPage)
        }.collect { ref ->
            if (ref == null || ref == currentOpened) return@collect
            currentOnShow(ref)
            // The photo returns to its thumbnail, which has to be in view for that.
            gridState.reveal(ref.volume, ref.id, barPx)
        }
    }

    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    ViewerScreen(
        items = { items },
        state = state,
        cellOf = { page ->
            val ref = items.grid.refAt(page)
            gridState.boundsOf(ref.volume, ref.id, isRtl)
        },
        onClosed = onClosed,
        skipSeconds = skipSeconds,
        autoPlay = autoPlay,
        onFiles = { action -> onFiles(action, items.grid.refAt(state.pager.currentPage)) },
        onFavorite = { on -> onFavorite(items.grid.refAt(state.pager.currentPage), on) },
        onDelete = { onDelete(items.grid.refAt(state.pager.currentPage)) },
        onEdit = { onEdit(items.grid.refAt(state.pager.currentPage)) },
    )
}

private fun LibraryGrid.refAt(page: Int): MediaRef {
    val item = page.coerceIn(0, items.size - 1)
    return MediaRef(volumes[items.volume(item)], items.id(item))
}
