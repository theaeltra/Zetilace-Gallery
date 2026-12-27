package com.zetilace.gallery.ui.library

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import com.zetilace.gallery.R
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.MediaThumb
import com.zetilace.gallery.data.thumbRequest
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.OnPhoto
import com.zetilace.gallery.ui.theme.PhotoScrim
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlinx.coroutines.flow.first

/** One square of the grid. [onSettled] is called once the thumbnail is there or has failed. */
@Composable
internal fun PhotoCell(
    thumb: MediaThumb,
    durationMs: Int,
    day: String?,
    isFavorite: Boolean,
    isSkimming: () -> Boolean,
    isSelecting: Boolean,
    isSelected: Boolean,
    onSettled: () -> Unit,
    onClick: () -> Unit,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    // Read without observing, otherwise every cell is composed again when skimming starts.
    var isReady by remember(thumb) {
        mutableStateOf(Snapshot.withoutReadObservation { !isSkimming() } || isInMemory(context, thumb))
    }
    if (!isReady) {
        LaunchedEffect(thumb) {
            snapshotFlow { isSkimming() }.first { !it }
            isReady = true
        }
    }
    val request = remember(thumb, context) { thumbRequest(context, thumb) }
    var isMissing by remember(thumb) { mutableStateOf(false) }
    val kind = stringResource(
        when (thumb.kind) {
            MediaKind.Photo -> R.string.kind_photo
            MediaKind.Video -> R.string.kind_video
            MediaKind.Animation -> R.string.kind_animation
        },
    )
    val badge = when (thumb.kind) {
        MediaKind.Photo -> null
        MediaKind.Video -> if (durationMs > 0) formatDuration(durationMs) else kind
        MediaKind.Animation -> kind
    }
    val selectLabel = stringResource(R.string.select)
    val favorite = if (isFavorite) stringResource(R.string.favorite) else null
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.surfaceSubtle)
            .clearAndSetSemantics {
                role = Role.Image
                contentDescription = listOfNotNull(kind, badge.takeIf { it != kind }, day, favorite).joinToString()
                if (isSelecting) selected = isSelected
                onClick {
                    onClick()
                    true
                }
                onLongClick(selectLabel) {
                    onSelect()
                    true
                }
            }
            .clickable(onClick = onClick),
    ) {
        Photo(isSelecting, isSelected) {
            if (isMissing) {
                Icon(
                    imageVector = ZetilaceIcons.MissingImage,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.Center).size(24.dp),
                    tint = ZetilaceTheme.colors.textSecondary,
                )
            }
            if (isReady) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = { onSettled() },
                    onError = {
                        isMissing = true
                        onSettled()
                    },
                    contentScale = ContentScale.Crop,
                )
            }
            if (badge != null || isFavorite) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(BadgeScrim)
                        .padding(start = 4.dp, top = 12.dp, end = 6.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isFavorite) {
                        Icon(ZetilaceIcons.HeartFilled, contentDescription = null, Modifier.size(16.dp), tint = OnPhoto)
                    }
                    Text(
                        text = badge.orEmpty(),
                        modifier = Modifier.weight(1f),
                        style = ZetilaceTheme.typography.caption,
                        color = OnPhoto,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                    )
                }
            }
        }
        if (isSelecting) SelectionMark(isSelected, Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

/** Shrinks what is selected. */
@Composable
private fun Photo(isSelecting: Boolean, isSelected: Boolean, content: @Composable BoxScope.() -> Unit) {
    // Only animated while selecting, to keep scrolling cheap.
    val modifier = if (isSelecting) {
        val scale = animateFloatAsState(if (isSelected) SELECTED_SCALE else 1f, label = "selected")
        Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
    } else {
        Modifier
    }
    Box(modifier.fillMaxSize(), content = content)
}

/** An empty circle, or a check on the accent color. */
@Composable
internal fun SelectionMark(isSelected: Boolean, modifier: Modifier = Modifier) {
    val fill = if (isSelected) ZetilaceTheme.colors.accent else PhotoScrim
    Box(
        modifier = modifier.size(24.dp).background(fill, CircleShape).border(1.5.dp, OnPhoto, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Icon(
                imageVector = ZetilaceIcons.Check,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = ZetilaceTheme.colors.onAccent,
            )
        }
    }
}

private const val SELECTED_SCALE = 0.88f

private fun isInMemory(context: Context, thumb: MediaThumb): Boolean =
    SingletonImageLoader.get(context).memoryCache?.get(MemoryCache.Key(thumb.key)) != null

private val BadgeScrim = Brush.verticalGradient(listOf(Color.Transparent, PhotoScrim))

/** `0:07`, `12:30` or `1:02:03`. */
internal fun formatDuration(ms: Int): String {
    val seconds = ms / 1000
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    val rest = (seconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$rest" else "$minutes:$rest"
}
