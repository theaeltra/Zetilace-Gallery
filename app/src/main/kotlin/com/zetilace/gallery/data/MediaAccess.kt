package com.zetilace.gallery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat

enum class MediaAccess {
    None,

    /** Only the items picked by the user, Android 14 and later. */
    Partial,

    /** All media can be seen but not changed. */
    ReadOnly,
    Full,
}

fun currentMediaAccess(context: Context): MediaAccess = mediaAccess(
    sdk = Build.VERSION.SDK_INT,
    allFiles = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager(),
    isGranted = {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    },
)

internal fun mediaAccess(sdk: Int, allFiles: Boolean, isGranted: (String) -> Boolean): MediaAccess {
    if (sdk < 30) {
        return when {
            !isGranted(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccess.None
            isGranted(Manifest.permission.WRITE_EXTERNAL_STORAGE) -> MediaAccess.Full
            else -> MediaAccess.ReadOnly
        }
    }
    if (allFiles) return MediaAccess.Full
    if (sdk < 33) {
        return if (isGranted(Manifest.permission.READ_EXTERNAL_STORAGE)) MediaAccess.ReadOnly else MediaAccess.None
    }
    val images = isGranted(Manifest.permission.READ_MEDIA_IMAGES)
    val video = isGranted(Manifest.permission.READ_MEDIA_VIDEO)
    return when {
        images && video -> MediaAccess.ReadOnly
        images || video -> MediaAccess.Partial
        sdk >= 34 && isGranted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.Partial
        else -> MediaAccess.None
    }
}

/** Runtime permissions to ask for. From Android 11 on they only allow viewing. */
fun runtimePermissions(sdk: Int = Build.VERSION.SDK_INT): Array<String> = buildList {
    when {
        sdk < 30 -> {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        sdk < 33 -> add(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
            if (sdk >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }
    }
    if (sdk >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
}.toTypedArray()
