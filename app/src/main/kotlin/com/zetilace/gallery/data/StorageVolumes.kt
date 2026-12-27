package com.zetilace.gallery.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.zetilace.gallery.core.FolderRef
import java.io.File

/**
 * [name] is the MediaStore volume name, or starts with [SCANNED] if MediaStore does not know the volume. It stays the
 * same when the volume is mounted elsewhere.
 */
data class MediaVolume(val name: String, val root: String) {
    val isScanned: Boolean get() = isScannedVolume(name)
}

/** True for volumes that this app searches by itself, such as USB drives. */
internal fun isScannedVolume(name: String): Boolean = name.startsWith(SCANNED)

/** Mounted volumes that this app can read. */
internal fun mediaVolumes(context: Context): List<MediaVolume> {
    if (Build.VERSION.SDK_INT < 29) return legacyVolumes(context)
    val known = MediaStore.getExternalVolumeNames(context)
    if (Build.VERSION.SDK_INT < 30) return legacyVolumes(context).filter { it.name in known }
    val volumes = context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
        val root = volume.directory?.path ?: return@mapNotNull null
        val name = volume.mediaStoreVolumeName
        when {
            // MediaStore only reads storage that is visible to all apps. USB drives are mounted elsewhere.
            name == null || !root.startsWith("/storage/") -> scannedVolume(volume.uuid ?: File(root).name, root)
            name in known -> MediaVolume(name, root)
            else -> null
        }
    }
    return volumes + TestData.volumes(context).mapNotNull { scannedVolume(it.name, it.path) }
}

@RequiresApi(30)
private fun scannedVolume(id: String, root: String): MediaVolume? =
    MediaVolume(SCANNED + id, root).takeIf { Environment.isExternalStorageManager() && File(root).canRead() }

/** Name of the storage as shown in the system settings. */
internal fun volumeLabel(context: Context, root: String): String {
    val manager = context.getSystemService(StorageManager::class.java)
    val volume = if (Build.VERSION.SDK_INT >= 30) {
        manager.storageVolumes.find { it.directory?.path == root }
    } else {
        manager.getStorageVolume(File(root))
    }
    return volume?.getDescription(context) ?: File(root).name
}

/** Mounted memory cards that apps cannot change by path. */
internal fun cardRoots(context: Context): List<String> {
    if (Build.VERSION.SDK_INT >= 30) return emptyList()
    return legacyVolumes(context).filter { it.name != PRIMARY }.map { it.root }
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

private const val SCANNED = "files:"

/** Same as `MediaStore.VOLUME_EXTERNAL_PRIMARY`, which needs Android 10. */
private const val PRIMARY = "external_primary"

/** Where an absolute path is, or null if it is not on any of [volumes]. */
internal fun placeOf(path: String, volumes: List<MediaVolume>): FolderRef? {
    val volume = volumes.filter { path.startsWith(it.root + "/") }.maxByOrNull { it.root.length } ?: return null
    return FolderRef(volume.name, path.substring(volume.root.length + 1))
}
