package com.zetilace.gallery.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val HIDE_AFTER_MS = 1500L

/** Photos load once the handle has rested this long. */
private const val SKIM_MS = 120L

/** A handle at the edge that reaches any date in one drag. Shows while the grid moves. */
@Composable
internal fun FastScroller(
    state: LibraryGridState,
    grid: LibraryGrid,
    geometry: GridGeometry,
    labels: DayLabels,
    modifier: Modifier = Modifier,
) {
    val list = state.list
    var isDragging by remember { mutableStateOf(false) }
    var isVisible by remember { mutableStateOf(false) }
    val isActive = isDragging || list.isScrollInProgress
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(isActive) {
        if (isActive) {
            isVisible = true
        } else {
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(HIDE_AFTER_MS, containsControls = true)
                    ?: HIDE_AFTER_MS,
            )
            isVisible = false
        }
    }

    var moves by remember { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        try {
            snapshotFlow { moves }.collectLatest {
                delay(SKIM_MS)
                state.isSkimming = false
            }
        } finally {
            state.isSkimming = false
        }
    }

    BoxWithConstraints(modifier.fillMaxHeight()) {
        val viewport = constraints.maxHeight
        val scrollable = geometry.height - viewport
        if (scrollable < viewport) return@BoxWithConstraints

        val position by remember(list, geometry, scrollable) {
            derivedStateOf {
                val row = list.firstVisibleItemIndex - 1
                when {
                    row < 0 -> 0f
                    row >= geometry.size || !list.canScrollForward -> 1f
                    else -> {
                        val y = geometry.top(row) + list.firstVisibleItemScrollOffset
                        (y.toFloat() / scrollable).coerceIn(0f, 1f)
                    }
                }
            }
        }
        // The list moves in whole rows of pixels, the finger does not.
        var dragged by remember { mutableFloatStateOf(0f) }
        val currentPosition by rememberUpdatedState { position }
        val jump by rememberUpdatedState { fraction: Float ->
            when {
                fraction <= 0f -> list.requestScrollToItem(0)
                fraction >= 1f -> list.requestScrollToItem(geometry.size + 1)
                else -> {
                    val y = (fraction * scrollable).roundToInt()
                    val row = geometry.rowAt(y)
                    state.scrollTo(row, y - geometry.top(row))
                }
            }
        }

        AnimatedVisibility(isVisible, enter = fadeIn(), exit = fadeOut()) {
            Row(
                modifier = Modifier.offset {
                    val fraction = if (isDragging) dragged else position
                    IntOffset(0, (fraction * (viewport - 48.dp.roundToPx())).roundToInt())
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isDragging) Month(state, grid, geometry, labels)
                Handle(
                    position = { position },
                    onJump = { jump(it) },
                    modifier = Modifier.pointerInput(viewport) {
                        try {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragged = currentPosition()
                                    isDragging = true
                                },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false },
                            ) { change, amount ->
                                change.consume()
                                dragged = (dragged + amount / (viewport - size.height)).coerceIn(0f, 1f)
                                state.isSkimming = true
                                moves++
                                jump(dragged)
                            }
                        } finally {
                            isDragging = false
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun Handle(position: () -> Float, onJump: (Float) -> Unit, modifier: Modifier) {
    val description = stringResource(R.string.library_fast_scroll)
    Box(
        modifier = Modifier
            .size(48.dp)
            .systemGestureExclusion()
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(position(), 0f..1f)
                setProgress {
                    onJump(it.coerceIn(0f, 1f))
                    true
                }
            }
            .then(modifier),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier
                .padding(end = 4.dp)
                .size(width = 6.dp, height = 40.dp)
                .background(ZetilaceTheme.colors.accent, CircleShape),
        )
    }
}

@Composable
private fun Month(state: LibraryGridState, grid: LibraryGrid, geometry: GridGeometry, labels: DayLabels) {
    val list = state.list
    val section by remember(list, geometry) {
        derivedStateOf {
            geometry.sectionAt((list.firstVisibleItemIndex - 1).coerceIn(0, geometry.size - 1))
        }
    }
    val text = remember(section, grid, labels) {
        if (section < grid.sections.size) grid.sections.day(section)?.let(labels::month) else null
    } ?: return
    Text(
        text = text,
        modifier = Modifier
            .background(ZetilaceTheme.colors.surface, CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = ZetilaceTheme.typography.body,
        color = ZetilaceTheme.colors.textPrimary,
        maxLines = 1,
    )
}
