package com.zetilace.gallery.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ThumbnailUtils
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
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.size.Precision
import com.zetilace.gallery.GalleryApp
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.core.TrashedFile
import com.zetilace.gallery.root.LockedFile
import com.zetilace.gallery.root.RootFiles
import java.io.File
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

/** Where the original of a library item can be read. */
fun mediaUri(volume: String, id: Long, kind: MediaKind): Uri {
    if (isScannedVolume(volume)) return FilesProvider.uri(volume, id)
    // Older versions keep all volumes in one collection.
    val store = if (Build.VERSION.SDK_INT >= 29) volume else "external"
    val collection = if (kind == MediaKind.Video) {
        MediaStore.Video.Media.getContentUri(store)
    } else {
        MediaStore.Images.Media.getContentUri(store)
    }
    return ContentUris.withAppendedId(collection, TestData.storeId(id))
}

/** Shows the other size until this one is loaded, if that is in memory. */
fun thumbRequest(context: Context, thumb: MediaThumb): ImageRequest = ImageRequest.Builder(context)
    .data(thumb)
    .size(thumb.size.px)
    .placeholderMemoryCacheKey(thumb.copy(size = thumb.size.other).key)
    .build()

/**
 * Loads [MediaThumb] and, for the viewer, originals. There is no disk cache, as MediaStore already
 * has one for thumbnails.
 */
fun imageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(ThumbKeyer)
        add(ThumbFetcher.Factory(context.contentResolver))
        add(LockedFileKeyer)
        add(LockedFileFetcher.Factory(context))
        add(VideoFileKeyer)
        add(VideoFileFetcher.Factory)
        add(if (Build.VERSION.SDK_INT >= 28) AnimatedImageDecoder.Factory() else GifDecoder.Factory())
    }
    .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
    .diskCache(null)
    .precision(Precision.INEXACT)
    .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(PARALLEL))
    .build()

private const val PARALLEL = 6
private const val RETRY_MS = 30_000L

/** Thumbnail of a file that MediaStore does not know. */
fun fileThumbRequest(context: Context, file: TrashedFile): ImageRequest = ImageRequest.Builder(context)
    .data(if (file.kind == MediaKind.Video) VideoFile(file.path, file.modifiedS) else File(file.path))
    .size(ThumbSize.Small.px)
    .build()

private data class VideoFile(val path: String, val modifiedS: Long)

private object VideoFileKeyer : Keyer<VideoFile> {
    override fun key(data: VideoFile, options: Options): String = "${data.path}/${data.modifiedS}"
}

private class VideoFileFetcher(private val video: VideoFile) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bitmap = if (Build.VERSION.SDK_INT >= 29) {
            val size = Size(ThumbSize.Small.px, ThumbSize.Small.px)
            ThumbnailUtils.createVideoThumbnail(File(video.path), size, null)
        } else {
            @Suppress("DEPRECATION")
            ThumbnailUtils.createVideoThumbnail(video.path, MediaStore.Video.Thumbnails.MINI_KIND)
                ?: throw IOException("No thumbnail")
        }
        return ImageFetchResult(image = bitmap.asImage(), isSampled = false, dataSource = DataSource.DISK)
    }

    object Factory : Fetcher.Factory<VideoFile> {
        override fun create(data: VideoFile, options: Options, imageLoader: ImageLoader): Fetcher =
            VideoFileFetcher(data)
    }
}

private object LockedFileKeyer : Keyer<LockedFile> {
    override fun key(data: LockedFile, options: Options): String = data.path
}

/** Keeps only the thumbnail, because copies of all photos would fill the storage. */
private class LockedFileFetcher(
    private val root: RootFiles,
    private val file: LockedFile,
    private val options: Options,
    private val loader: ImageLoader,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val copy = root.fetch(file) ?: throw IOException("Could not read a locked file")
        try {
            val request = ImageRequest.Builder(options.context)
                .data(copy)
                .size(options.size)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
            val image = loader.execute(request).image ?: throw IOException("No thumbnail")
            return ImageFetchResult(image = image, isSampled = true, dataSource = DataSource.DISK)
        } finally {
            copy.parentFile?.deleteRecursively()
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<LockedFile> {
        override fun create(data: LockedFile, options: Options, imageLoader: ImageLoader): Fetcher {
            val root = (context.applicationContext as GalleryApp).container.root
            return LockedFileFetcher(root, data, options, imageLoader)
        }
    }
}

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
        val uri = mediaUri(thumb.volume, thumb.id, thumb.kind)
        val result = runCatching {
            if (isScannedVolume(thumb.volume)) {
                loadFromFile(uri, size, signal)
            } else {
                resolver.loadThumbnail(uri, size, signal)
            }
        }
        continuation.resumeWith(result)
    }

    @RequiresApi(29)
    private fun loadFromFile(uri: Uri, size: Size, signal: CancellationSignal): Bitmap {
        @Suppress("DEPRECATION")
        val columns = arrayOf(MediaStore.MediaColumns.DATA)
        val path = resolver.query(uri, columns, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val file = File(path ?: throw IOException("File is gone"))
        return if (thumb.kind == MediaKind.Video) {
            ThumbnailUtils.createVideoThumbnail(file, size, signal)
        } else {
            ThumbnailUtils.createImageThumbnail(file, size, signal)
        }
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
