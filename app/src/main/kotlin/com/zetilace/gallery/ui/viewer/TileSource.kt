package com.zetilace.gallery.ui.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import java.io.Closeable
import java.io.IOException

/** Reads parts of a large photo at full resolution. Not thread-safe. */
internal class TileSource private constructor(
    private val file: ParcelFileDescriptor,
    private val decoder: BitmapRegionDecoder,
    private val quarterTurns: Int,
) : Closeable {
    /** Size of the upright photo. */
    val size: IntSize = if (quarterTurns % 2 == 0) {
        IntSize(decoder.width, decoder.height)
    } else {
        IntSize(decoder.height, decoder.width)
    }

    fun decode(tile: Tile): Bitmap? {
        val area = storedArea(tile.area(size), size, quarterTurns)
        val options = BitmapFactory.Options().apply { inSampleSize = tile.sample }
        val bitmap = try {
            decoder.decodeRegion(Rect(area.left, area.top, area.right, area.bottom), options)
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        if (quarterTurns == 0) return bitmap
        val turn = Matrix().apply { postRotate(quarterTurns * 90f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
    }

    override fun close() {
        decoder.recycle()
        file.close()
    }

    companion object {
        private val Formats = setOf("image/jpeg", "image/png", "image/webp")

        /** Returns null if the format cannot be read in parts. */
        fun open(context: Context, uri: Uri): TileSource? = try {
            context.contentResolver.openFileDescriptor(uri, "r")?.let { file ->
                val source = runCatching { open(context, uri, file) }.getOrNull()
                if (source == null) file.close()
                source
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // Providers of other apps may throw anything.
            null
        }

        private fun open(context: Context, uri: Uri, file: ParcelFileDescriptor): TileSource? {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outMimeType !in Formats) return null
            // Decoders ignore the orientation of PNG files.
            val quarterTurns = if (bounds.outMimeType == "image/png") {
                0
            } else {
                val exif = resolver.openInputStream(uri)?.use { ExifInterface(it) } ?: return null
                if (exif.isFlipped) return null
                exif.rotationDegrees / 90
            }
            @Suppress("DEPRECATION") // The replacement needs Android 12.
            val decoder = BitmapRegionDecoder.newInstance(file.fileDescriptor, false) ?: return null
            return TileSource(file, decoder, quarterTurns)
        }
    }
}
