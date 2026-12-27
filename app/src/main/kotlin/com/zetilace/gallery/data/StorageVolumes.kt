package com.zetilace.gallery.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import java.io.File

/** [name] is the MediaStore volume name. It stays the same when the volume is mounted elsewhere. */
data class MediaVolume(val name: String, val root: String)

/** Mounted volumes that MediaStore knows about. */
internal fun mediaVolumes(context: Context): List<MediaVolume> {
    val volumes = if (Build.VERSION.SDK_INT >= 30) {
        val manager = context.getSystemService(StorageManager::class.java)
        manager.storageVolumes.mapNotNull { volume ->
            val name = volume.mediaStoreVolumeName ?: return@mapNotNull null
            val root = volume.directory ?: return@mapNotNull null
            MediaVolume(name, root.path)
        }
    } else {
        legacyVolumes(context)
    }
    if (Build.VERSION.SDK_INT < 29) return volumes
    val known = MediaStore.getExternalVolumeNames(context)
    return volumes.filter { it.name in known }
}

/** Name of the storage as shown in the system settings. */
internal fun volumeLabel(context: Context, root: String): String {
    val volume = context.getSystemService(StorageManager::class.java).getStorageVolume(File(root))
    return volume?.getDescription(context) ?: File(root).name
}

private fun legacyVolumes(context: Context): List<MediaVolume> {
    @Suppress("DEPRECATION")
    val primary = Environment.getExternalStorageDirectory().path
    return context.getExternalFilesDirs(null).filterNotNull().mapNotNull { dir ->
        val root = dir.path.substringBefore("/Android/", "")
        when {
            root.isEmpty() || Environment.getExternalStorageState(dir) != Environment.MEDIA_MOUNTED -> null
            root == primary -> MediaVolume(PRIMARY, root)
            else -> MediaVolume(File(root).name.lowercase(), root)
        }
    }
}

/** Same as `MediaStore.VOLUME_EXTERNAL_PRIMARY`, which needs Android 10. */
private const val PRIMARY = "external_primary"
