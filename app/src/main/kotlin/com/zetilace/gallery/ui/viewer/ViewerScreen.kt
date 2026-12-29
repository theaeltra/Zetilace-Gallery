package com.zetilace.gallery.ui.viewer

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.MediaThumb
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Shows [items], of which there must be at least one, over the whole window. They are read as
 * state, so that they can change together with the page of the pager. [cellOf] finds the thumbnail
 * that a page came from and returns to, if that is on screen.
 */
@Composable
fun ViewerScreen(
    items: () -> ViewerItems,
    state: ViewerState,
    cellOf: (page: Int) -> Rect?,
    onClosed: () -> Unit,
    skipSeconds: Int,
    autoPlay: Boolean = false,
    onFiles: ((FileAction) -> Unit)? = null,
    onFavorite: ((Boolean) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val video = rememberVideoState()
    val currentCellOf by rememberUpdatedState(cellOf)
    val currentOnClosed by rememberUpdatedState(onClosed)
    val pager = state.pager
    fun currentPage() = pager.currentPage.coerceIn(0, items().size - 1)
    val shown = items()
    val item = shown[currentPage()]

    val close: () -> Unit = {
        scope.launch {
            if (state.isClosing) return@launch
            state.showsInfo = false
            video.pause()
            val page = currentPage()
            state.pages[items().key(page)]?.animateTo(scope, Zoom())
            try {
                state.close(currentCellOf(page))
            } finally {
                if (isActive) currentOnClosed()
            }
        }
    }

    PredictiveBackHandler(enabled = !state.isClosing) { events ->
        val cell = currentCellOf(currentPage())
        try {
            events.collect { state.peek(cell, it.progress) }
            close()
        } catch (e: CancellationException) {
            scope.launch { state.open(cell) }
            throw e
        }
    }
    LaunchedEffect(state) { state.open(currentCellOf(currentPage())) }
    LaunchedEffect(video, autoPlay) {
        if (!autoPlay) return@LaunchedEffect
        // Not while paging, so that passing a video does not load it.
        snapshotFlow {
            if (pager.isScrollInProgress || state.isSkimming || state.isClosing) null else items()[currentPage()]
        }.collect { if (it?.kind == MediaKind.Video && video.uri != it.uri) video.toggle(it.uri) }
    }
    LaunchedEffect(video) {
        snapshotFlow { items()[currentPage()].uri }.collect { if (video.uri != it) video.stop() }
    }
    LaunchedEffect(state) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            if (settled >= items().size) return@collect
            val key = items().key(settled)
            state.pages.forEach { (other, page) -> if (other != key) page.reset() }
        }
    }
    SystemBars(isVisible = state.showsControls || state.isClosing)

    val background = animateColorAsState(
        targetValue = if (state.showsControls) ZetilaceTheme.colors.viewerBackground else Color.Black,
        label = "background",
    )
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(background.value, alpha = state.alpha(size.height).coerceIn(0f, 1f))
        },
    ) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                state.place(this, state.pages[items().key(currentPage())]?.area?.fitted)
            },
            beyondViewportPageCount = 1,
            pageSpacing = 16.dp,
            userScrollEnabled = !state.isClosing,
            // The pager may ask for a page of the previous list, so both read the current one.
            key = { index -> items().let { if (index < it.size) it.key(index) else -1L - index } },
        ) { index ->
            val all = items()
            if (index < all.size) ViewerPage(all[index], all.key(index), state, video, skipSeconds, scope, close)
        }
        ViewerControls(shown, item, state, video, onFiles, onFavorite, onDelete, onEdit, close)
    }
    if (state.showsInfo) InfoSheet(item, onDismiss = { state.showsInfo = false })
}

@Composable
private fun ViewerPage(
    item: ViewerItem,
    key: Long,
    state: ViewerState,
    video: VideoState,
    skipSeconds: Int,
    scope: CoroutineScope,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val page = remember(item) { PageState(item.kind != MediaKind.Video, cachedSize(context, item.thumb)) }
    DisposableEffect(key, page) {
        state.pages[key] = page
        onDispose { if (state.pages[key] === page) state.pages.remove(key) }
    }
    val description = stringResource(
        when (item.kind) {
            MediaKind.Photo -> R.string.kind_photo
            MediaKind.Video -> R.string.kind_video
            MediaKind.Animation -> R.string.kind_animation
        },
    )
    val currentSkip by rememberUpdatedState(skipSeconds)
    val toggleControls = { state.showsControls = !state.showsControls }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { page.resize(it.toSize()) }
            .semantics {
                contentDescription = description
                onClick {
                    toggleControls()
                    true
                }
            }
            .pointerInput(page) {
                val zoom = { at: Offset -> page.doubleTap(scope, at) }
                val skip = { at: Offset ->
                    if (video.uri == item.uri) video.skipBy(if (at.x < size.width / 2) -currentSkip else currentSkip)
                }
                detectTapGestures(
                    onDoubleTap = if (page.canZoom) zoom else skip,
                    onTap = { toggleControls() },
                )
            }
            .pointerInput(page) {
                detectPageGestures(
                    page = page,
                    scope = scope,
                    onPull = state::pullBy,
                    onPullEnd = { isClosing -> if (isClosing) onClose() else state.endPull(scope) },
                    onInfo = {
                        state.showsControls = true
                        state.showsInfo = true
                    },
                )
            },
    ) {
        if (item.kind == MediaKind.Video) {
            VideoPage(item, page, video, showsControls = state.showsControls && !state.isClosing)
        } else {
            PhotoPage(item, page, state.isSkimming)
        }
    }
}

/** Hides the system bars together with the controls, and brings them back at the end. */
@Composable
private fun SystemBars(isVisible: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    DisposableEffect(controller) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
    LaunchedEffect(controller, isVisible) {
        if (isVisible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** The shape of the photo is known at once if its thumbnail is in memory. */
private fun cachedSize(context: Context, thumb: MediaThumb?): Size? {
    val cache = SingletonImageLoader.get(context).memoryCache
    if (thumb == null || cache == null) return null
    val image = cache[MemoryCache.Key(thumb.key)]?.image
        ?: cache[MemoryCache.Key(thumb.copy(size = thumb.size.other).key)]?.image
        ?: return null
    return Size(image.width.toFloat(), image.height.toFloat())
}
