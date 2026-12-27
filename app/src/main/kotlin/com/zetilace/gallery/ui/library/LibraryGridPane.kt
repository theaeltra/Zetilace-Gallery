package com.zetilace.gallery.ui.library

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.core.GridRow
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.ThumbSize
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.countText
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.permission.AccessNotice
import com.zetilace.gallery.ui.permission.AccessRequester
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Gap = 2.dp
private val ScrollEdge = 72.dp

/** Per second, at the very edge. */
private val ScrollSpeed = 1400.dp
internal val CompactBarHeight = 44.dp
private const val HEADER_KEY = 1L shl 62
private const val KEY_MASK = (1L shl 52) - 1

/** Media by day. [bottomPadding] is the space taken by whatever floats above the grid. */
@Composable
internal fun LibraryGridPane(
    latest: LibraryGrid,
    access: MediaAccess,
    requester: AccessRequester,
    state: LibraryGridState,
    selection: SelectionState,
    bottomPadding: Dp,
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    onFavorite: (ids: Map<String, LongArray>, on: Boolean) -> Unit,
    onOpen: (volume: String, id: Long) -> Unit,
) {
    // Putting the list back in place stops a fling, so new content waits for its end.
    var shown by remember { mutableStateOf(latest) }
    LaunchedEffect(latest) {
        snapshotFlow { state.list.isScrollInProgress || selection.isDragging }.first { !it }
        selection.show(latest)
        shown = latest
    }
    // A plain value: the list calls the lambdas below again before the next composition, and a new grid would not
    // match the geometry that they hold.
    val grid = shown
    DisposableEffect(state) {
        onDispose { state.scale = 1f }
    }
    val topInset = stableInsets.asPaddingValues().calculateTopPadding()
    val labels = rememberDayLabels()
    var isDrawn by remember { mutableStateOf(false) }
    ReportDrawnWhen { isDrawn }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal))
            .onGloballyPositioned { state.position = it.positionInRoot() },
    ) {
        val width = constraints.maxWidth
        val level = state.level
        val columns = grid.columnOptions[level]
        val density = LocalDensity.current
        val gapPx = with(density) { Gap.roundToPx() }
        val headerPx = with(density) {
            (24.dp.toPx() + ZetilaceTheme.typography.sectionTitle.lineHeight.toPx()).toInt()
        }
        val rowPx = (width + gapPx) / columns
        val geometry = remember(grid, level, headerPx, rowPx) {
            GridGeometry(grid.rows[level], grid.sections, headerPx, rowPx)
        }
        SideEffect {
            state.gapPx = gapPx
            state.show(grid, level, geometry)
        }

        val scope = rememberCoroutineScope()
        val haptics = LocalHapticFeedback.current
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val finger = remember { mutableStateOf(Offset.Unspecified) }
        val topPx = with(density) { (topInset + CompactBarHeight).toPx() }
        val bottomPx = with(density) { bottomPadding.toPx() }
        ScrollAtEdges(state, selection, finger, topPx, bottomPx, isRtl)
        val dragSelection = Modifier.pointerInput(state, selection, haptics, isRtl) {
            detectLongPressDrag(
                canStart = { !state.list.isScrollInProgress },
                onStart = { position ->
                    val item = state.itemAt(position, isRtl, isExact = true)
                    if (item != null) {
                        finger.value = Offset.Unspecified
                        selection.beginDrag(item)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    item != null
                },
                onMove = { position ->
                    finger.value = position
                    state.itemAt(position, isRtl, isExact = false)?.let(selection::dragTo)
                },
                onEnd = selection::endDrag,
            )
        }
        Box(
            // The outer one sees touches first and keeps them from the pinch.
            modifier = Modifier.fillMaxSize().then(dragSelection).pointerInput(state, haptics, scope) {
                var settling: Job? = null
                detectPinch(
                    onStart = { center ->
                        settling?.cancel()
                        state.startPinch(center, size)
                    },
                    onZoom = { factor ->
                        if (state.zoom(factor)) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onEnd = {
                        settling = scope.launch {
                            animate(
                                initialValue = state.scale,
                                targetValue = 1f,
                                animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
                            ) { value, _ -> state.scale = value }
                        }
                    },
                )
            },
        ) {
            LazyColumn(
                state = state.list,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = state.scale
                    scaleY = state.scale
                    transformOrigin = state.origin
                },
                contentPadding = PaddingValues(top = topInset, bottom = bottomPadding),
            ) {
                item(key = -1L, contentType = "title") {
                    Column(Modifier.fillMaxWidth()) {
                        ScreenTitle(title, onBack) {
                            actions()
                            BarButton(ZetilaceIcons.Select, R.string.select, onClick = selection::begin)
                            BarButton(ZetilaceIcons.PhotoSize, R.string.library_photo_size) { state.nextLevel(grid) }
                        }
                        AccessNotice(access, requester, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
                items(
                    count = geometry.size,
                    key = { row ->
                        if (geometry.isHeader(row)) {
                            HEADER_KEY or ((grid.sections.day(geometry.sectionAt(row)) ?: 0) and KEY_MASK)
                        } else {
                            val item = geometry.firstItem(row)
                            (grid.items.volume(item).toLong() shl 52) or (grid.items.id(item) and KEY_MASK)
                        }
                    },
                    contentType = { row -> if (geometry.isHeader(row)) "header" else "photos" },
                ) { row ->
                    val day = grid.sections.day(geometry.sectionAt(row))
                    val label = remember(day, labels) { day?.let(labels::day) }
                    if (geometry.isHeader(row)) {
                        val section = geometry.sectionAt(row)
                        val start = grid.sections.start(section)
                        DayHeader(
                            text = label.orEmpty(),
                            items = start until start + grid.sections.count(section),
                            selection = selection,
                            height = with(density) { headerPx.toDp() },
                        )
                    } else {
                        PhotoRow(
                            grid = grid,
                            row = GridRow(grid.rows[level][row]),
                            columns = columns,
                            rowPx = rowPx,
                            gapPx = gapPx,
                            day = label,
                            selection = selection,
                            isSkimming = { state.isSkimming },
                            onSettled = { isDrawn = true },
                            onOpen = onOpen,
                        )
                    }
                }
                item(key = -2L, contentType = "count") { Count(grid.items.size) }
            }
        }

        if (selection.isActive) {
            SelectionBar(selection, grid.items.size, topInset, onFavorite)
        } else {
            CompactBar(state, grid, geometry, labels, title, onBack, topInset)
        }
        FastScroller(
            state = state,
            grid = grid,
            geometry = geometry,
            labels = labels,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topInset + CompactBarHeight, bottom = bottomPadding),
        )
    }
}

/** Keeps the grid moving while a selecting finger is near its top or bottom. */
@Composable
private fun ScrollAtEdges(
    state: LibraryGridState,
    selection: SelectionState,
    finger: State<Offset>,
    topPx: Float,
    bottomPx: Float,
    isRtl: Boolean,
) {
    if (!selection.isDragging) return
    val density = LocalDensity.current
    LaunchedEffect(state, topPx, bottomPx, isRtl) {
        val edge = with(density) { ScrollEdge.toPx() }
        val fastest = with(density) { ScrollSpeed.toPx() }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = (now - last) / 1e9f
            last = now
            val position = finger.value
            if (position.isUnspecified) continue
            val bottom = state.list.layoutInfo.viewportSize.height - bottomPx
            val speed = edgeSpeed(position.y, topPx, bottom, edge)
            if (speed == 0f) continue
            state.list.scrollBy(speed * fastest * seconds)
            state.itemAt(position, isRtl, isExact = false)?.let(selection::dragTo)
        }
    }
}

@Composable
private fun DayHeader(text: String, items: IntRange, selection: SelectionState, height: Dp) {
    Row(
        modifier = Modifier.fillMaxWidth().height(height).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f).padding(bottom = 8.dp).semantics { heading() },
            style = ZetilaceTheme.typography.sectionTitle,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selection.isActive) {
            val isSelected by remember(selection, items) { derivedStateOf { selection.items.containsAll(items) } }
            val label = stringResource(R.string.select_day, text)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .toggleable(isSelected, role = Role.Checkbox) { selection.toggle(items) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                SelectionMark(isSelected)
            }
        }
    }
}

@Composable
private fun SelectionState.isSelected(item: Int): Boolean {
    if (!isActive) return false
    val isSelected by remember(this, item) { derivedStateOf { item in items } }
    return isSelected
}

/** Covers the title while selecting. */
@Composable
private fun SelectionBar(
    selection: SelectionState,
    size: Int,
    topInset: Dp,
    onFavorite: (ids: Map<String, LongArray>, on: Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ZetilaceTheme.colors.background)
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(start = 4.dp, top = topInset, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(ZetilaceIcons.Close, R.string.select_cancel, onClick = selection::clear)
        Text(
            text = if (selection.count == 0) {
                stringResource(R.string.select_hint)
            } else {
                countText(R.plurals.selected_count, selection.count)
            },
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = ZetilaceTheme.typography.sectionTitle,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selection.count > 0) {
            val areFavorites by remember(selection) { derivedStateOf(selection::areFavorites) }
            BarButton(
                icon = if (areFavorites) ZetilaceIcons.HeartFilled else ZetilaceIcons.Heart,
                label = if (areFavorites) R.string.favorite_remove else R.string.favorite_add,
            ) {
                onFavorite(selection.media(), !areFavorites)
                selection.clear()
            }
        }
        val all = stringResource(if (selection.count == size) R.string.select_none else R.string.select_all)
        QuietButton(all, onClick = { selection.toggle(0 until size) }, modifier = Modifier)
    }
}

@Composable
private fun PhotoRow(
    grid: LibraryGrid,
    row: GridRow,
    columns: Int,
    rowPx: Int,
    gapPx: Int,
    day: String?,
    selection: SelectionState,
    isSkimming: () -> Boolean,
    onSettled: () -> Unit,
    onOpen: (volume: String, id: Long) -> Unit,
) {
    val size = ThumbSize.forCell(rowPx)
    Layout(
        content = {
            for (item in row.start until row.start + row.count) {
                val thumb = remember(grid, item, size) {
                    grid.thumb(item, size)
                }
                PhotoCell(
                    thumb = thumb,
                    durationMs = grid.items.durationMs(item),
                    day = day,
                    isFavorite = grid.items.isFavorite(item),
                    isSkimming = isSkimming,
                    isSelecting = selection.isActive,
                    isSelected = selection.isSelected(item),
                    onSettled = onSettled,
                    onClick = {
                        if (selection.isActive) selection.toggle(item) else onOpen(thumb.volume, thumb.id)
                    },
                    onSelect = { selection.toggle(item) },
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        // Spreads leftover pixels, so that the last column ends at the edge.
        fun left(column: Int) = column * (width + gapPx) / columns
        val cells = measurables.mapIndexed { column, cell ->
            cell.measure(Constraints.fixed(left(column + 1) - gapPx - left(column), rowPx - gapPx))
        }
        layout(width, rowPx) {
            cells.forEachIndexed { column, cell -> cell.placeRelative(left(column), 0) }
        }
    }
}

@Composable
private fun Count(count: Int) {
    Text(
        text = countText(R.plurals.media_count, count),
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        style = ZetilaceTheme.typography.caption,
        color = ZetilaceTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
    )
}

/** Replaces the title once it is out of view, and names the day at the top. */
@Composable
private fun CompactBar(
    state: LibraryGridState,
    grid: LibraryGrid,
    geometry: GridGeometry,
    labels: DayLabels,
    title: String,
    onBack: (() -> Unit)?,
    topInset: Dp,
) {
    val list = state.list
    val barPx = with(LocalDensity.current) { CompactBarHeight.roundToPx() }
    val isVisible by remember(list, barPx) {
        derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > barPx / 2 }
    }
    val section by remember(list, geometry, barPx) {
        derivedStateOf {
            val item = list.layoutInfo.visibleItemsInfo.lastOrNull { it.offset <= barPx }
            val row = (item?.index ?: 0) - 1
            if (row in 0 until geometry.size) geometry.sectionAt(row) else -1
        }
    }
    val label = remember(section, grid, labels, title) {
        grid.sections.takeIf { section in 0 until it.size }?.day(section)?.let(labels::day) ?: title
    }
    AnimatedVisibility(isVisible, enter = fadeIn(), exit = fadeOut()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ZetilaceTheme.colors.background.copy(alpha = 0.92f))
                .padding(top = topInset)
                .heightIn(min = CompactBarHeight)
                .padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) BarButton(ZetilaceIcons.Back, R.string.viewer_back, onBack)
            Text(
                text = label,
                style = ZetilaceTheme.typography.sectionTitle,
                color = ZetilaceTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
