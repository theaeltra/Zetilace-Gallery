package com.zetilace.gallery.ui.viewer

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.delay

/** The only player of the viewer. It exists from the first playback until the viewer closes. */
@Stable
class VideoState(private val context: Context) {
    var player by mutableStateOf<ExoPlayer?>(null)
        private set

    /** The video in the player. */
    var uri by mutableStateOf<Uri?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0)
        private set
    var durationMs by mutableLongStateOf(0)
        private set
    var isMuted by mutableStateOf(false)
        private set
    var isRepeating by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    /** The jump that was just made, until its notice is gone. */
    var skip by mutableStateOf<Skip?>(null)
        private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = update()
    }

    fun toggle(uri: Uri) {
        val player = player ?: create()
        if (this.uri != uri || hasFailed) {
            this.uri = uri
            positionMs = 0
            durationMs = 0
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.play()
        } else if (isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    @OptIn(UnstableApi::class)
    fun scrubTo(positionMs: Long) {
        val player = player ?: return
        player.isScrubbingModeEnabled = true
        player.seekTo(positionMs)
        this.positionMs = positionMs
    }

    @OptIn(UnstableApi::class)
    fun endScrub() {
        player?.isScrubbingModeEnabled = false
    }

    /** Jumps by [seconds], back if negative. Jumps in quick succession are counted together. */
    fun skipBy(seconds: Int) {
        val player = player ?: return
        if (uri == null || hasFailed) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val target = skipTarget(player.currentPosition, seconds * 1000L, duration)
        player.seekTo(target)
        positionMs = target
        val last = skip?.seconds ?: 0
        skip = Skip(if (last > 0 == seconds > 0) last + seconds else seconds)
    }

    fun endSkip() {
        skip = null
    }

    fun toggleSound() {
        isMuted = !isMuted
        player?.volume = if (isMuted) 0f else 1f
    }

    fun toggleRepeat() {
        isRepeating = !isRepeating
        player?.repeatMode = repeatMode()
    }

    fun nextSpeed() {
        speed = Speeds[(Speeds.indexOf(speed) + 1) % Speeds.size]
        player?.setPlaybackSpeed(speed)
    }

    fun pause() {
        player?.pause()
    }

    /** Unloads the video but keeps the player for the next one. */
    fun stop() {
        if (uri == null) return
        uri = null
        skip = null
        endScrub()
        player?.run {
            stop()
            clearMediaItems()
        }
    }

    fun release() {
        player?.run {
            removeListener(listener)
            release()
        }
        player = null
        uri = null
        isPlaying = false
    }

    internal fun update() {
        val player = player ?: return
        hasFailed = player.playerError != null
        isPlaying = player.playWhenReady &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        positionMs = player.currentPosition
        durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
    }

    /** Only plays files. The default sources throw on links to streams, which other apps may send. */
    @OptIn(UnstableApi::class)
    private fun create(): ExoPlayer = ExoPlayer
        .Builder(context, ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context)))
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
        .also {
            it.addListener(listener)
            it.volume = if (isMuted) 0f else 1f
            it.repeatMode = repeatMode()
            it.setPlaybackSpeed(speed)
            player = it
        }

    private fun repeatMode() = if (isRepeating) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF

    private companion object {
        val Speeds = listOf(1f, 1.5f, 2f, 0.5f)
    }
}

/** Each jump is a new one, even if it is as long as the last. */
class Skip(val seconds: Int)

/** [durationMs] is 0 while it is not known. */
internal fun skipTarget(positionMs: Long, changeMs: Long, durationMs: Long): Long {
    val target = (positionMs + changeMs).coerceAtLeast(0)
    return if (durationMs > 0) target.coerceAtMost(durationMs) else target
}

@Composable
internal fun rememberVideoState(): VideoState {
    val context = LocalContext.current.applicationContext
    val state = remember { VideoState(context) }
    val view = LocalView.current
    DisposableEffect(state) { onDispose { state.release() } }
    LifecycleStartEffect(state) { onStopOrDispose { state.pause() } }
    if (state.isPlaying) {
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        LaunchedEffect(state) {
            while (true) {
                state.update()
                delay(POLL_MS)
            }
        }
    }
    return state
}

private const val POLL_MS = 250L
