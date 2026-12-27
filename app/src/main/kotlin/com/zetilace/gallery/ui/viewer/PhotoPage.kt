package com.zetilace.gallery.ui.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.BitmapImage
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImage
import coil3.compose.useExistingImageAsPlaceholder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.zetilace.gallery.R
import com.zetilace.gallery.data.thumbRequest
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Largest side for formats that cannot be read in parts. */
private const val MAX_WHOLE_PX = 4096

private const val MAX_TILES = 48

private enum class Detail { Unknown, Tiles, Whole }

/**
 * Shows the thumbnail, then the photo in screen size, then its details when zoomed in. While the user
 * [skims][isSkimming] through many photos, the thumbnail has to do.
 */
@OptIn(ExperimentalCoilApi::class)
@Composable
internal fun PhotoPage(item: ViewerItem, page: PageState, isSkimming: Boolean) {
    var isLoaded by remember(item) { mutableStateOf(false) }
    var isStill by remember(item) { mutableStateOf(false) }
    var hasFailed by remember(item) { mutableStateOf(false) }
    var detail by remember(item) { mutableStateOf(Detail.Unknown) }
    val tiles = remember(item) { mutableStateMapOf<Tile, ImageBitmap>() }
    val context = LocalContext.current

    if (isStill) {
        LaunchedEffect(item, page) {
            snapshotFlow { page.zoom.isZoomed }.first { it }
            var opened: TileSource? = null
            try {
                // The result of withContext is lost when the page leaves in the meantime.
                withContext(NonCancellable + Dispatchers.IO) { opened = TileSource.open(context, item.uri) }
                val source = opened
                if (source == null) {
                    detail = Detail.Whole
                    return@LaunchedEffect
                }
                detail = Detail.Tiles
                if (source.size.width <= (page.image?.width ?: 0f)) return@LaunchedEffect
                page.image = Size(source.size.width.toFloat(), source.size.height.toFloat())
                loadTiles(page, source, tiles)
            } finally {
                opened?.close()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = page.zoom.scale
                scaleY = page.zoom.scale
                translationX = page.zoom.offset.x
                translationY = page.zoom.offset.y
            },
        ) {
            if (item.thumb != null && !isLoaded) {
                AsyncImage(
                    model = remember(item) { thumbRequest(context, item.thumb) },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = {
                        if (page.image == null) page.image = it.result.image.run { sizeOf(width, height) }
                    },
                    contentScale = ContentScale.Fit,
                )
            }
            val viewport = page.viewport
            if (!viewport.isEmpty() && (isLoaded || !isSkimming)) {
                AsyncImage(
                    model = remember(item, viewport) {
                        ImageRequest.Builder(context)
                            .data(item.uri)
                            .size(viewport.width.toInt(), viewport.height.toInt())
                            // A few photos would push all thumbnails of the grid out of memory.
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            // Keeps the photo visible while it is loaded again after a rotation.
                            .useExistingImageAsPlaceholder(true)
                            .build()
                    },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = {
                        val image = it.result.image
                        if (detail == Detail.Unknown) page.image = sizeOf(image.width, image.height)
                        isStill = image is BitmapImage
                        isLoaded = true
                        hasFailed = false
                    },
                    onError = { hasFailed = true },
                    contentScale = ContentScale.Fit,
                )
            }
            if (detail == Detail.Whole && page.zoom.isZoomed) {
                AsyncImage(
                    model = remember(item) {
                        ImageRequest.Builder(context)
                            .data(item.uri)
                            .size(MAX_WHOLE_PX)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .build()
                    },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }
        if (tiles.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) { drawTiles(page, tiles) }
        }
        if (hasFailed && !isLoaded) FailedMessage(Modifier.align(Alignment.Center))
    }
}

private fun sizeOf(width: Int, height: Int): Size? =
    if (width > 0 && height > 0) Size(width.toFloat(), height.toFloat()) else null

/** Keeps the visible part of the photo sharp until cancelled. */
private suspend fun loadTiles(page: PageState, source: TileSource, tiles: MutableMap<Tile, ImageBitmap>) {
    snapshotFlow {
        val zoom = page.zoom
        val area = page.area
        if (zoom.isZoomed && area != null) {
            // Slightly soft tiles are hard to notice and need a quarter of the memory.
            tilesFor(area.visible(zoom), source.size, sampleFor(area.density(zoom) * 1.4f))
        } else {
            emptyList()
        }
    }.collectLatest { needed ->
        if (needed.isEmpty()) tiles.clear()
        for (tile in needed) {
            if (tile in tiles) continue
            currentCoroutineContext().ensureActive()
            // Runs to the end, as the source must not be closed while it is in use.
            val bitmap = withContext(NonCancellable + Dispatchers.IO) { source.decode(tile) } ?: continue
            val unused = tiles.keys.filter { it !in needed }
            unused.take((tiles.size + 1 - MAX_TILES).coerceAtLeast(0)).forEach { tiles.remove(it) }
            tiles[tile] = bitmap.asImageBitmap()
        }
    }
}

private fun DrawScope.drawTiles(page: PageState, tiles: Map<Tile, ImageBitmap>) {
    val area = page.area ?: return
    val scale = 1 / area.density(page.zoom)
    val image = IntSize(area.image.width.roundToInt(), area.image.height.roundToInt())
    val origin = size.center + page.zoom.offset - Offset(image.width * scale / 2, image.height * scale / 2)
    // Sharper tiles are drawn over coarser ones that are still around.
    for (tile in tiles.keys.sortedByDescending { it.sample }) {
        val bitmap = tiles[tile] ?: continue
        val part = tile.area(image)
        // Both sides are rounded, so that there are no gaps between tiles.
        val left = (origin.x + part.left * scale).roundToInt()
        val top = (origin.y + part.top * scale).roundToInt()
        val right = (origin.x + part.right * scale).roundToInt()
        val bottom = (origin.y + part.bottom * scale).roundToInt()
        if (right <= 0 || bottom <= 0 || left >= size.width || top >= size.height) continue
        drawImage(bitmap, dstOffset = IntOffset(left, top), dstSize = IntSize(right - left, bottom - top))
    }
}

@Composable
internal fun FailedMessage(modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val colors = ZetilaceTheme.colors
    Column(
        modifier = modifier
            .padding(32.dp)
            // Readable over the thumbnail and the black background too.
            .background(colors.surface, RoundedCornerShape(12.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = ZetilaceIcons.MissingImage,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = colors.textSecondary,
        )
        Text(
            text = stringResource(R.string.viewer_failed),
            style = ZetilaceTheme.typography.body,
            color = colors.textPrimary,
        )
        if (onRetry != null) QuietButton(stringResource(R.string.retry), onRetry, Modifier)
    }
}
