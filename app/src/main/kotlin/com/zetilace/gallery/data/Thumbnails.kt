package com.zetilace.gallery.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.annotation.RequiresApi
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.size.Precision
import com.zetilace.gallery.core.MediaKind
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine

/** A thumbnail made by the system. */
data class MediaThumb(
    val volume: String,
    val id: Long,
    val kind: MediaKind,
    /** Part of the key, because an edited file keeps its id. */
    val modifiedS: Long,
    val quarterTurns: Int,
    val size: ThumbSize,
) {
    val key: String get() = "$volume/$id/$modifiedS/${size.name}"
}

/** Few sizes, so that thumbnails stay useful when the number of columns changes. */
enum class ThumbSize(val px: Int) {
    Small(256),
    Large(512);

    val other: ThumbSize get() = if (this == Small) Large else Small

    companion object {
        fun forCell(px: Int): ThumbSize = if (px <= 300) Small else Large
    }
}

/** Loads [MediaThumb] and nothing else. There is no disk cache, as MediaStore already has one. */
fun thumbnailLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(ThumbKeyer)
        add(ThumbFetcher.Factory(context.contentResolver))
    }
    .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
    .diskCache(null)
    .precision(Precision.INEXACT)
    .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(PARALLEL))
    .build()

private const val PARALLEL = 6
private const val RETRY_MS = 30_000L

private object ThumbKeyer : Keyer<MediaThumb> {
    override fun key(data: MediaThumb, options: Options): String = data.key
}

private class ThumbFetcher(
    private val resolver: ContentResolver,
    private val thumb: MediaThumb,
    /** When each broken thumbnail failed. */
    private val broken: LruCache<String, Long>,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val now = SystemClock.elapsedRealtime()
        if (broken.get(thumb.key)?.let { now - it < RETRY_MS } == true) throw IOException("Failed before")
        val bitmap = try {
            if (Build.VERSION.SDK_INT >= 29) load() else loadLegacy()
        } catch (e: IOException) {
            // Otherwise a damaged file is decoded again each time it scrolls into view.
            broken.put(thumb.key, now)
            throw e
        }
        return ImageFetchResult(image = bitmap.asImage(), isSampled = false, dataSource = DataSource.DISK)
    }

    @RequiresApi(29)
    private suspend fun load(): Bitmap = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        val size = Size(thumb.size.px, thumb.size.px)
        continuation.resumeWith(runCatching { resolver.loadThumbnail(uri(thumb.volume), size, signal) })
    }

    @Suppress("DEPRECATION")
    private suspend fun loadLegacy(): Bitmap {
        val id = TestData.storeId(thumb.id)
        val group = groups.incrementAndGet()
        val isVideo = thumb.kind == MediaKind.Video
        val bitmap = suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                // Asks another process, and cancellation usually comes from the main thread.
                Dispatchers.IO.asExecutor().execute {
                    if (isVideo) {
                        MediaStore.Video.Thumbnails.cancelThumbnailRequest(resolver, id, group)
                    } else {
                        MediaStore.Images.Thumbnails.cancelThumbnailRequest(resolver, id, group)
                    }
                }
            }
            val result = runCatching {
                if (isVideo) {
                    val kind = MediaStore.Video.Thumbnails.MINI_KIND
                    MediaStore.Video.Thumbnails.getThumbnail(resolver, id, group, kind, null)
                } else {
                    val kind = MediaStore.Images.Thumbnails.MINI_KIND
                    MediaStore.Images.Thumbnails.getThumbnail(resolver, id, group, kind, null)
                } ?: throw IOException("No thumbnail")
            }
            continuation.resumeWith(result)
        }
        // Before Android 10, the system ignores the orientation of photos.
        if (isVideo || thumb.quarterTurns == 0) return bitmap
        val turn = Matrix().apply { postRotate(thumb.quarterTurns * 90f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
    }

    private fun uri(volume: String): Uri {
        val collection = if (thumb.kind == MediaKind.Video) {
            MediaStore.Video.Media.getContentUri(volume)
        } else {
            MediaStore.Images.Media.getContentUri(volume)
        }
        return ContentUris.withAppendedId(collection, TestData.storeId(thumb.id))
    }

    private companion object {
        /** The system cancels by group, so each request gets its own. */
        val groups = AtomicLong()
    }

    class Factory(private val resolver: ContentResolver) : Fetcher.Factory<MediaThumb> {
        private val broken = LruCache<String, Long>(500)

        override fun create(data: MediaThumb, options: Options, imageLoader: ImageLoader): Fetcher =
            ThumbFetcher(resolver, data, broken)
    }
}
