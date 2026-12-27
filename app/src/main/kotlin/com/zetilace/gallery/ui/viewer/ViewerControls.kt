package com.zetilace.gallery.ui.viewer

import android.content.ContentResolver
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.MediaDetails
import com.zetilace.gallery.data.ThumbSize
import com.zetilace.gallery.data.loadDetails
import com.zetilace.gallery.data.openMediaWith
import com.zetilace.gallery.data.setAsWallpaper
import com.zetilace.gallery.data.shareMedia
import com.zetilace.gallery.data.thumbRequest
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.MenuItem
import com.zetilace.gallery.ui.components.MoreMenu
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.library.formatDuration
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import java.text.NumberFormat
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val BAR_ALPHA = 0.92f
private val StripCellWidth = 40.dp
private val StripCellHeight = 48.dp
private val StripGap = 2.dp

/** From this distance on, the strip jumps instead of running past all thumbnails in between. */
private const val STRIP_JUMP = 20

/** While skimming, only photos that stay for this long get their date looked up. */
private const val SKIM_DELAY_MS = 150L

@Composable
internal fun ViewerControls(
    items: ViewerItems,
    item: ViewerItem,
    state: ViewerState,
    video: VideoState,
    onFiles: ((FileAction) -> Unit)?,
    onFavorite: ((Boolean) -> Unit)?,
    onDelete: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val page = state.pager.currentPage.coerceIn(0, items.size - 1)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = state.alpha(size.height).coerceIn(0f, 1f) }) {
        AnimatedVisibility(
            visible = state.showsControls,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            TopBar(item, state, state.pages[items.key(page)], onFiles, onEdit, onClose)
        }
        AnimatedVisibility(
            visible = state.showsControls,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            BottomBar(items, item, state, video, items.isFavorite(page), onFavorite, onDelete)
        }
    }
}

/** Touches on a bar are not meant for the photo behind it. */
@Composable
private fun Modifier.bar(sides: WindowInsetsSides): Modifier = fillMaxWidth()
    .background(ZetilaceTheme.colors.surface.copy(alpha = BAR_ALPHA))
    .pointerInput(Unit) { detectTapGestures {} }
    .windowInsetsPadding(stableInsets.only(sides))

@Composable
private fun TopBar(
    item: ViewerItem,
    state: ViewerState,
    page: PageState?,
    onFiles: ((FileAction) -> Unit)?,
    onEdit: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val details by produceState(MediaDetails(), item.uri) {
        if (state.isSkimming) delay(SKIM_DELAY_MS)
        value = loadDetails(context, item.uri)
    }
    val dateMs = details.dateMs
    Row(
        modifier = Modifier.bar(WindowInsetsSides.Horizontal + WindowInsetsSides.Top).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(ZetilaceIcons.Back, R.string.viewer_back, onClose)
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val title = if (dateMs != null) {
                DateUtils.formatDateTime(context, dateMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
            } else {
                details.name.orEmpty()
            }
            Text(
                text = title,
                style = ZetilaceTheme.typography.body,
                fontWeight = FontWeight.SemiBold,
                color = ZetilaceTheme.colors.textPrimary,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
            )
            if (dateMs != null) {
                Text(
                    text = DateUtils.formatDateTime(context, dateMs, DateUtils.FORMAT_SHOW_TIME),
                    style = ZetilaceTheme.typography.caption,
                    color = ZetilaceTheme.colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
        // Android does not allow passing on a plain path.
        val canPassOn = !item.uri.isFile
        val canZoom = page?.canZoom == true
        if (!canPassOn && !canZoom) {
            Spacer(Modifier.size(48.dp))
        } else {
            MoreMenu { close ->
                if (page != null && canZoom) {
                    MenuItem(if (page.zoom.isZoomed) R.string.viewer_zoom_out else R.string.viewer_zoom_in) {
                        close()
                        page.toggleZoom(scope)
                    }
                }
                if (onEdit != null && item.kind == MediaKind.Photo) {
                    MenuItem(R.string.edit_title) {
                        close()
                        onEdit()
                    }
                }
                if (onFiles != null) {
                    MenuItem(R.string.viewer_copy) {
                        close()
                        onFiles(FileAction.Copy)
                    }
                    MenuItem(R.string.viewer_move) {
                        close()
                        onFiles(FileAction.Move)
                    }
                }
                if (canPassOn) {
                    MenuItem(R.string.viewer_open_with) {
                        close()
                        scope.launch { openMediaWith(context, item.uri, item.kind) }
                    }
                }
                if (canPassOn && item.kind != MediaKind.Video) {
                    MenuItem(R.string.viewer_wallpaper) {
                        close()
                        scope.launch { setAsWallpaper(context, item.uri, item.kind) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(
    items: ViewerItems,
    item: ViewerItem,
    state: ViewerState,
    video: VideoState,
    isFavorite: Boolean,
    onFavorite: ((Boolean) -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.bar(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)) {
        if (video.uri == item.uri && video.durationMs > 0) Timeline(video)
        if (items.size > 1) Strip(items, state)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!item.uri.isFile) {
                BarButton(ZetilaceIcons.Share, R.string.viewer_share) {
                    scope.launch { shareMedia(context, item.uri, item.kind) }
                }
            }
            if (onFavorite != null) {
                IconToggleButton(checked = isFavorite, onCheckedChange = onFavorite, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (isFavorite) ZetilaceIcons.HeartFilled else ZetilaceIcons.Heart,
                        contentDescription = stringResource(R.string.favorite),
                        tint = if (isFavorite) ZetilaceTheme.colors.accent else ZetilaceTheme.colors.textPrimary,
                    )
                }
            }
            if (item.kind == MediaKind.Video) VideoButtons(video)
            BarButton(ZetilaceIcons.Info, R.string.viewer_info) { state.showsInfo = true }
            if (onDelete != null) BarButton(ZetilaceIcons.Trash, R.string.action_delete, onDelete)
        }
    }
}

@Composable
private fun VideoButtons(video: VideoState) {
    BarButton(
        icon = if (video.isMuted) ZetilaceIcons.Muted else ZetilaceIcons.Sound,
        label = if (video.isMuted) R.string.viewer_unmute else R.string.viewer_mute,
        onClick = video::toggleSound,
    )
    val speedLabel = stringResource(R.string.viewer_speed)
    val locale = LocalLocale.current.platformLocale
    val speed = remember(locale, video.speed) { NumberFormat.getInstance(locale).format(video.speed) }
    val speedValue = stringResource(R.string.viewer_speed_value, speed)
    TextButton(
        onClick = video::nextSpeed,
        modifier = Modifier.semantics {
            contentDescription = speedLabel
            stateDescription = speedValue
        },
    ) {
        Text(
            text = speedValue,
            style = ZetilaceTheme.typography.body,
            fontWeight = FontWeight.SemiBold,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
        )
    }
    IconToggleButton(
        checked = video.isRepeating,
        onCheckedChange = { video.toggleRepeat() },
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            imageVector = ZetilaceIcons.Repeat,
            contentDescription = stringResource(R.string.viewer_repeat),
            tint = if (video.isRepeating) ZetilaceTheme.colors.accent else ZetilaceTheme.colors.textPrimary,
        )
    }
}

@Composable
private fun Timeline(video: VideoState) {
    val colors = ZetilaceTheme.colors
    val label = stringResource(R.string.viewer_position)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TimeText(video.positionMs)
        Slider(
            value = video.positionMs.coerceIn(0, video.durationMs).toFloat(),
            onValueChange = { video.scrubTo(it.toLong()) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            valueRange = 0f..video.durationMs.toFloat(),
            onValueChangeFinished = video::endScrub,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.surfaceSubtle,
            ),
        )
        TimeText(video.durationMs)
    }
}

@Composable
private fun TimeText(ms: Long) {
    Text(
        text = formatDuration(ms.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()),
        style = ZetilaceTheme.typography.caption,
        color = ZetilaceTheme.colors.textSecondary,
        maxLines = 1,
    )
}

/** Follows the pager, or leads it while it is dragged. Only a shortcut, so hidden from TalkBack. */
@Composable
private fun Strip(viewerItems: ViewerItems, state: ViewerState) {
    val pager = state.pager
    val list = rememberLazyListState(initialFirstVisibleItemIndex = pager.currentPage)
    val isDragged by list.interactionSource.collectIsDraggedAsState()
    val halfCellPx = with(LocalDensity.current) { (StripCellWidth / 2).toPx() }
    val center by remember(list, halfCellPx) {
        derivedStateOf {
            list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > halfCellPx) 1 else 0
        }
    }
    LaunchedEffect(list) {
        snapshotFlow { isDragged to list.isScrollInProgress }.collectLatest { (isDragged, isScrolling) ->
            if (isDragged) {
                state.isSkimming = true
            } else if (!isScrolling) {
                // Between the end of a drag and its fling, nothing moves for a moment.
                delay(50)
                state.isSkimming = false
            }
        }
    }
    DisposableEffect(state) { onDispose { state.isSkimming = false } }
    LaunchedEffect(list, pager) {
        snapshotFlow { if (state.isSkimming) center else -1 }.collect { page ->
            if (page in 0 until pager.pageCount && page != pager.currentPage) pager.requestScrollToPage(page)
        }
    }
    LaunchedEffect(list, pager) {
        snapshotFlow { if (state.isSkimming) -1 else pager.currentPage }.collectLatest { page ->
            when {
                page < 0 -> Unit
                abs(page - center) > STRIP_JUMP -> list.scrollToItem(page)
                else -> list.animateScrollToItem(page)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics {}) {
        LazyRow(
            state = list,
            contentPadding = PaddingValues(horizontal = ((maxWidth - StripCellWidth) / 2).coerceAtLeast(0.dp)),
            horizontalArrangement = Arrangement.spacedBy(StripGap),
        ) {
            items(viewerItems.size) { index ->
                // The list may ask for an item that has just been removed.
                if (index < viewerItems.size) {
                    StripCell(viewerItems[index], isCurrent = index == pager.currentPage) {
                        pager.requestScrollToPage(index)
                    }
                }
            }
        }
    }
}

@Composable
private fun StripCell(item: ViewerItem, isCurrent: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val request = remember(item) { item.thumb?.let { thumbRequest(context, it.copy(size = ThumbSize.Small)) } }
    AsyncImage(
        model = request,
        contentDescription = null,
        modifier = Modifier
            .size(StripCellWidth, StripCellHeight)
            .background(ZetilaceTheme.colors.surfaceSubtle)
            .border(2.dp, if (isCurrent) ZetilaceTheme.colors.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(if (isCurrent) 2.dp else 0.dp),
        contentScale = ContentScale.Crop,
    )
}

private val Uri.isFile: Boolean get() = scheme == ContentResolver.SCHEME_FILE
