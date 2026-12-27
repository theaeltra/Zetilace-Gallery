package com.zetilace.gallery.ui.library

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.zetilace.gallery.ui.viewer.LibraryItems
import com.zetilace.gallery.ui.viewer.ViewerScreen
import com.zetilace.gallery.ui.viewer.ViewerState
import java.io.Serializable

data class MediaRef(val volume: String, val id: Long) : Serializable

/** Pages through [grid], starting at [opened]. [isFresh] is false when it was already open before. */
@Composable
fun LibraryViewer(
    grid: LibraryGrid,
    gridState: LibraryGridState,
    opened: MediaRef,
    isFresh: Boolean,
    onShow: (MediaRef) -> Unit,
    onClosed: () -> Unit,
) {
    val start = remember { grid.indexOf(opened.volume, opened.id) }
    if (start < 0) {
        LaunchedEffect(Unit) { onClosed() }
        return
    }

    val currentOpened by rememberUpdatedState(opened)
    val currentOnShow by rememberUpdatedState(onShow)
    // Changes together with the page below, so that the two always match.
    var items by remember { mutableStateOf(LibraryItems(grid)) }
    val state = remember { ViewerState(PagerState(start) { items.size }, isOpen = !isFresh) }
    SideEffect {
        val old = items.grid
        if (old === grid) return@SideEffect
        val page = state.pager.currentPage
        val found = grid.find(old, page)
        items = LibraryItems(grid)
        state.pager.requestScrollToPage(if (found >= 0) found else page.coerceIn(0, grid.items.size - 1))
    }

    val barPx = with(LocalDensity.current) { CompactBarHeight.roundToPx() }
    LaunchedEffect(state, barPx) {
        snapshotFlow { items.grid.refAt(state.pager.currentPage) }.collect { ref ->
            if (ref == currentOpened) return@collect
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
    )
}

private fun LibraryGrid.refAt(page: Int): MediaRef {
    val item = page.coerceIn(0, items.size - 1)
    return MediaRef(volumes[items.volume(item)], items.id(item))
}
