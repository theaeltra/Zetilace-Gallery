package com.zetilace.gallery.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything is optional, because files opened from other apps may come with nothing but a name. */
data class MediaDetails(
    val name: String? = null,
    val folder: String? = null,
    val sizeBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val dateMs: Long? = null,
)

data class PhotoDetails(
    val camera: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Android may have removed the location, because this app lacks the permission for it. */
    val needsLocationAccess: Boolean = false,
)

suspend fun loadDetails(context: Context, uri: Uri): MediaDetails = withContext(Dispatchers.IO) {
    if (uri.scheme == ContentResolver.SCHEME_FILE) return@withContext fileDetails(uri)
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.details() else null
        } ?: MediaDetails()
    } catch (_: RuntimeException) {
        // Other apps throw all kinds of exceptions here.
        MediaDetails()
    }
}

/** Reads the file itself, so only for the one photo whose details are shown. */
suspend fun loadPhotoDetails(context: Context, uri: Uri): PhotoDetails = withContext(Dispatchers.IO) {
    val isStored = Build.VERSION.SDK_INT >= 29 && uri.authority == MediaStore.AUTHORITY
    val hasAccess = !isStored || hasLocationAccess(context)
    val source = if (Build.VERSION.SDK_INT >= 29 && isStored && hasAccess) MediaStore.setRequireOriginal(uri) else uri
    val exif = try {
        context.contentResolver.openFileDescriptor(source, "r")?.use { ExifInterface(it.fileDescriptor) }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
    val location = exif?.latLong
    PhotoDetails(
        camera = cameraName(exif?.getAttribute(ExifInterface.TAG_MAKE), exif?.getAttribute(ExifInterface.TAG_MODEL)),
        latitude = location?.get(0),
        longitude = location?.get(1),
        needsLocationAccess = location == null && !hasAccess,
    )
}

private fun hasLocationAccess(context: Context): Boolean = Build.VERSION.SDK_INT < 29 ||
    context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Many models already start with the name of the maker. */
internal fun cameraName(make: String?, model: String?): String? {
    val maker = make?.trim().orEmpty()
    val name = model?.trim().orEmpty()
    return when {
        name.startsWith(maker, ignoreCase = true) -> name
        else -> "$maker $name".trim()
    }.ifEmpty { null }
}

private fun fileDetails(uri: Uri): MediaDetails {
    val file = File(uri.path ?: return MediaDetails())
    return MediaDetails(
        name = file.name,
        folder = file.parent,
        sizeBytes = file.length().takeIf { it > 0 },
        dateMs = file.lastModified().takeIf { it > 0 },
    )
}

@Suppress("DEPRECATION")
private fun Cursor.details(): MediaDetails {
    val turns = number("orientation") ?: 0
    val isSideways = turns == 90L || turns == 270L
    val width = number(MediaStore.MediaColumns.WIDTH)?.toInt()
    val height = number(MediaStore.MediaColumns.HEIGHT)?.toInt()
    return MediaDetails(
        name = text(MediaStore.MediaColumns.DISPLAY_NAME),
        folder = text(MediaStore.MediaColumns.DATA)?.let { File(it).parent }
            ?: text("relative_path")?.trimEnd('/'),
        sizeBytes = number(MediaStore.MediaColumns.SIZE),
        width = if (isSideways) height else width,
        height = if (isSideways) width else height,
        dateMs = number("datetaken") ?: number(MediaStore.MediaColumns.DATE_MODIFIED)?.let { it * 1000 },
    )
}

private fun Cursor.text(column: String): String? =
    getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)?.ifEmpty { null }

/** Missing values are often stored as 0. */
private fun Cursor.number(column: String): Long? =
    getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)?.takeIf { it > 0 }
