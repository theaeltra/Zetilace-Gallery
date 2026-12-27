package com.zetilace.gallery.data

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** [width] and [height] are those of the stored photo, before [turn]. [preview] is not turned either. */
class EditPhoto(
    val path: String,
    val type: String,
    val width: Int,
    val height: Int,
    val turn: Turn,
    val preview: Bitmap,
)

/** [path] is a file of this app. [isSmaller] if there was not enough memory for all pixels. */
class EditedPhoto(val path: String, val name: String, val isSmaller: Boolean)

/** Writes edited copies of photos. The photos themselves are only read. */
class PhotoEditor(private val context: Context, private val jobs: FileJobs) {
    /** Not the cache, which Android may empty before a copy has reached its folder. */
    private val folder by lazy { File(context.noBackupFilesDir, "edit") }

    /** Returns null if the photo cannot be read. */
    suspend fun load(path: String): EditPhoto? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val type = bounds.outMimeType
            if (type == null || bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            // The viewer ignores the orientation of other formats as well.
            val turn = if (type in TURNED_TYPES) Turn.of(ExifInterface(File(path)).orientation()) else Turn()
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > PREVIEW_SIZE) inSampleSize *= 2
            }
            val preview = BitmapFactory.decodeFile(path, options) ?: return@withContext null
            EditPhoto(path, type, bounds.outWidth, bounds.outHeight, turn, preview)
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Throws an [IOException] if the copy cannot be written. */
    suspend fun write(photo: EditPhoto, edit: PhotoEdit): EditedPhoto = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val file = File.createTempFile("edit", null, folder)
        try {
            val source = File(photo.path)
            val isTurned = photo.type == JPEG && edit.crop == CropArea.All && turnOnly(source, edit.turn, file)
            val edited = if (isTurned) {
                EditedPhoto(file.path, editedName(source.name, "jpg"), isSmaller = false)
            } else {
                writePixels(photo, edit, file)
            }
            ensureActive()
            // Keeps the copy next to the photo if there is no other date.
            file.setLastModified(source.lastModified())
            edited
        } catch (e: Throwable) {
            file.delete()
            throw if (e is RuntimeException && e !is CancellationException) IOException(e) else e
        }
    }

    /** Call once nothing reads the file of [edited] any more. */
    suspend fun discard(edited: EditedPhoto) = withContext(Dispatchers.IO) {
        if (!File(edited.path).delete()) Log.w(TAG, "Could not remove an edited file")
    }

    /** Removes copies that have reached their folder. */
    suspend fun clean() = withContext(Dispatchers.IO) {
        if (!jobs.isBusy) folder.deleteRecursively()
    }

    /** Needs no new pixels, so nothing gets lost. Returns false if the details of the photo cannot be changed. */
    private fun turnOnly(source: File, turn: Turn, file: File): Boolean {
        source.copyTo(file, overwrite = true)
        return try {
            ExifInterface(file).turn(turn).saveAttributes()
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not change the orientation", e)
            false
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not change the orientation", e)
            false
        }
    }

    private fun writePixels(photo: EditPhoto, edit: PhotoEdit, file: File): EditedPhoto {
        val area = edit.storedArea(photo.width, photo.height)
        // Formats that cannot be read in parts take up memory for the whole photo.
        val isInParts = photo.type in PART_TYPES
        val pixels = if (isInParts) area.width.toLong() * area.height else photo.width.toLong() * photo.height
        // Everything but a part of a JPEG is held twice, to be cut out or turned.
        val limit = freePixels() / if (photo.type == JPEG) 1 else 2
        val (bitmap, isPng, sample) = decodeToFit(photo, edit.turn, area, sampleFor(pixels, limit), isInParts)
        val isWritten = file.outputStream().use {
            bitmap.compress(if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, QUALITY, it)
        }
        bitmap.recycle()
        if (!isWritten) throw IOException("Could not encode the photo")
        copyDetails(File(photo.path), file, if (isPng) null else edit.turn)
        val extension = if (isPng) "png" else "jpg"
        return EditedPhoto(file.path, editedName(File(photo.path).name, extension), isSmaller = sample > 1)
    }

    private data class Pixels(val bitmap: Bitmap, val isPng: Boolean, val sample: Int)

    private fun decodeToFit(photo: EditPhoto, turn: Turn, area: PixelArea, sample: Int, isInParts: Boolean): Pixels =
        try {
            // The decoders report a lack of memory in either way.
            val bitmap = decode(photo, area, sample, isInParts) ?: throw OutOfMemoryError("Could not decode")
            val isPng = photo.type == PNG || bitmap.hasAlpha()
            // Not every app looks at the orientation of a PNG.
            Pixels(if (isPng) bitmap.turned(turn) else bitmap, isPng, sample)
        } catch (e: OutOfMemoryError) {
            if (sample >= MAX_SAMPLE) throw IOException(e)
            decodeToFit(photo, turn, area, sample * 2, isInParts)
        }

    private fun decode(photo: EditPhoto, area: PixelArea, sample: Int, isInParts: Boolean): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        if (isInParts) {
            @Suppress("DEPRECATION") // The replacement needs Android 12.
            val decoder = BitmapRegionDecoder.newInstance(photo.path, false) ?: throw IOException("Could not read")
            try {
                val part = Rect(area.left, area.top, area.left + area.width, area.top + area.height)
                return decoder.decodeRegion(part, options)
            } finally {
                decoder.recycle()
            }
        }
        val whole = BitmapFactory.decodeFile(photo.path, options) ?: return null
        val left = (area.left / sample).coerceIn(0, whole.width - 1)
        val top = (area.top / sample).coerceIn(0, whole.height - 1)
        val width = (area.width / sample).coerceIn(1, whole.width - left)
        val height = (area.height / sample).coerceIn(1, whole.height - top)
        val part = Bitmap.createBitmap(whole, left, top, width, height)
        if (part !== whole) whole.recycle()
        return part
    }

    private fun Bitmap.turned(turn: Turn): Bitmap {
        if (turn == Turn()) return this
        val matrix = Matrix().apply {
            if (turn.isMirrored) postScale(-1f, 1f)
            postRotate(turn.quarterTurns * 90f)
        }
        val turned = Bitmap.createBitmap(this, 0, 0, width, height, matrix, false)
        if (turned !== this) recycle()
        return turned
    }

    /** What can be held while leaving as much for the system and other apps. */
    private fun freePixels(): Long {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        return memory.availMem / BYTES_PER_PIXEL / 2
    }

    /** Date, place and camera. The size and the small preview inside of the photo no longer apply. */
    private fun copyDetails(from: File, to: File, turn: Turn?) {
        val source = try {
            ExifInterface(from)
        } catch (_: IOException) {
            null
        }
        val details = DETAILS.mapNotNull { tag -> source?.getAttribute(tag)?.let { tag to it } }
        if (details.isEmpty() && turn == null) return
        val target = ExifInterface(to)
        for ((tag, value) in details) target.setAttribute(tag, value)
        if (turn != null) target.turn(turn)
        target.saveAttributes()
    }

    private fun ExifInterface.orientation() = getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)

    private fun ExifInterface.turn(turn: Turn) = apply {
        setAttribute(ExifInterface.TAG_ORIENTATION, turn.exif.toString())
    }

    private companion object {
        const val TAG = "PhotoEditor"
        const val JPEG = "image/jpeg"
        const val PNG = "image/png"
        val TURNED_TYPES = setOf(JPEG, "image/webp", "image/heic", "image/heif")
        val PART_TYPES = setOf(JPEG, PNG, "image/webp")
        const val PREVIEW_SIZE = 2048
        const val QUALITY = 95
        const val BYTES_PER_PIXEL = 4
        val DETAILS = listOf(
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        )
    }
}
