package com.zetilace.gallery.ui.viewer

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.compose.AsyncImage
import com.zetilace.gallery.R
import com.zetilace.gallery.data.thumbRequest
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** Shows the thumbnail until this video is in the player. */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoPage(item: ViewerItem, page: PageState, video: VideoState, showsControls: Boolean) {
    val context = LocalContext.current
    val isLoaded = video.uri == item.uri
    val isPlaying = isLoaded && video.isPlaying
    val hasFailed = isLoaded && video.hasFailed
    Box(Modifier.fillMaxSize()) {
        if (item.thumb != null) {
            AsyncImage(
                model = remember(item) { thumbRequest(context, item.thumb) },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                onSuccess = {
                    val image = it.result.image
                    if (page.image == null) page.image = Size(image.width.toFloat(), image.height.toFloat())
                },
                contentScale = ContentScale.Fit,
            )
        }
        if (isLoaded && !hasFailed) {
            // Unlike a surface view, a texture view moves and fades together with the page.
            ContentFrame(
                player = video.player,
                modifier = Modifier.align(Alignment.Center),
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                shutter = {},
            )
        }
        if (hasFailed) {
            FailedMessage(Modifier.align(Alignment.Center), onRetry = { video.toggle(item.uri) })
        } else if (showsControls || !isPlaying) {
            IconButton(
                onClick = { video.toggle(item.uri) },
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .background(ZetilaceTheme.colors.surface.copy(alpha = 0.92f), CircleShape),
            ) {
                Icon(
                    imageVector = if (isPlaying) ZetilaceIcons.Pause else ZetilaceIcons.Play,
                    contentDescription = stringResource(if (isPlaying) R.string.viewer_pause else R.string.viewer_play),
                    modifier = Modifier.size(32.dp),
                    tint = ZetilaceTheme.colors.textPrimary,
                )
            }
        }
    }
}
