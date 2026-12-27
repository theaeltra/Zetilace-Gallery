package com.zetilace.gallery.ui.library

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.core.GridRow
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.ThumbSize
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.permission.AccessNotice
import com.zetilace.gallery.ui.permission.AccessRequester
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import java.text.NumberFormat
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Gap = 2.dp
internal val CompactBarHeight = 44.dp
private const val HEADER_KEY = 1L shl 62
private const val KEY_MASK = (1L shl 52) - 1

/** All media by day. [bottomPadding] is the space taken by whatever floats above the grid. */
@Composable
internal fun LibraryGridPane(
    latest: LibraryGrid,
    access: MediaAccess,
    requester: AccessRequester,
    state: LibraryGridState,
    bottomPadding: Dp,
    onOpen: (volume: String, id: Long) -> Unit,
) {
    // Putting the list back in place stops a fling, so new content waits for its end.
    var grid by remember { mutableStateOf(latest) }
    LaunchedEffect(latest) {
        snapshotFlow { state.list.isScrollInProgress }.first { !it }
        grid = latest
    }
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
        Box(
            modifier = Modifier.fillMaxSize().pointerInput(state, haptics, scope) {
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
                    Title(
                        access = access,
                        requester = requester,
                        onChangeSize = { state.nextLevel(grid) },
                    )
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
                        DayHeader(label.orEmpty(), with(density) { headerPx.toDp() })
                    } else {
                        PhotoRow(
                            grid = grid,
                            row = GridRow(grid.rows[level][row]),
                            columns = columns,
                            rowPx = rowPx,
                            gapPx = gapPx,
                            day = label,
                            isSkimming = { state.isSkimming },
                            onSettled = { isDrawn = true },
                            onOpen = onOpen,
                        )
                    }
                }
                item(key = -2L, contentType = "count") { Count(grid.items.size) }
            }
        }

        CompactBar(state, grid, geometry, labels, topInset)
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

@Composable
private fun Title(access: MediaAccess, requester: AccessRequester, onChangeSize: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.library_title),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = ZetilaceTheme.typography.screenTitle,
                color = ZetilaceTheme.colors.textPrimary,
            )
            IconButton(onClick = onChangeSize) {
                Icon(
                    imageVector = ZetilaceIcons.PhotoSize,
                    contentDescription = stringResource(R.string.library_photo_size),
                    tint = ZetilaceTheme.colors.textPrimary,
                )
            }
        }
        AccessNotice(access, requester, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

@Composable
private fun DayHeader(text: String, height: Dp) {
    Box(
        modifier = Modifier.fillMaxWidth().height(height).padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Text(
            text = text,
            modifier = Modifier.semantics { heading() },
            style = ZetilaceTheme.typography.sectionTitle,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
                    isSkimming = isSkimming,
                    onSettled = onSettled,
                    onOpen = { onOpen(thumb.volume, thumb.id) },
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
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(count, locale) { NumberFormat.getIntegerInstance(locale).format(count) }
    Text(
        text = pluralStringResource(R.plurals.media_count, count, number),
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
    val title = stringResource(R.string.library_title)
    val label = remember(section, grid, labels, title) {
        grid.sections.takeIf { section in 0 until it.size }?.day(section)?.let(labels::day) ?: title
    }
    AnimatedVisibility(isVisible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(ZetilaceTheme.colors.background.copy(alpha = 0.92f))
                .padding(top = topInset)
                .heightIn(min = CompactBarHeight)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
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
