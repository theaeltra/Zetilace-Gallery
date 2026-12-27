package com.zetilace.gallery.root

import com.zetilace.gallery.core.MediaKind

/** [path] is absolute and was reported by the root shell. */
data class LockedFile(val path: String, val kind: MediaKind) {
    val name: String get() = path.substringAfterLast('/')
}

/** [name] is the path below `Android/data`. */
data class LockedFolder(val path: String, val name: String, val files: List<LockedFile>)

/** Makes one word of any text for the shell. */
internal fun quoted(text: String): String = "'" + text.replace("'", "'\\''") + "'"

/** Lists media below [base], each path followed by NUL, because names can contain line breaks. */
internal fun findCommand(base: String): String {
    val names = KINDS.keys.joinToString(" -o ") { "-iname ${quoted("*.$it")}" }
    return "find ${quoted(base)} -type f \\( $names \\) -print0"
}

/** [path] must be resolved, so that it has no links or `..`. */
internal fun isInside(path: String, base: String): Boolean = path.startsWith("$base/")

/** [list] is the output of [findCommand] for [base]. */
internal fun lockedFolders(list: String, base: String): List<LockedFolder> = list.split('\u0000')
    .filter { isInside(it, base) }
    .mapNotNull { path -> KINDS[path.substringAfterLast('.').lowercase()]?.let { LockedFile(path, it) } }
    .groupBy { it.path.substringBeforeLast('/') }
    .map { (folder, files) ->
        LockedFolder(folder, folder.removePrefix("$base/"), files.sortedBy { it.name.lowercase() })
    }
    .sortedBy { it.name.lowercase() }

/** Places where the locked folder of a volume can be. The mounts of a root shell can differ from those of apps. */
internal fun lockedPlaces(root: String): List<String> {
    val id = root.substringAfterLast('/')
    val raw = if (root.startsWith("/storage/emulated/")) "/data/media/$id" else "/mnt/media_rw/$id"
    return listOf("$raw/Android/data", "$root/Android/data")
}

/** Same as `media_kind` in `scan.rs`. */
private val KINDS: Map<String, MediaKind> =
    listOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif", "bmp", "dng").associateWith { MediaKind.Photo } +
        mapOf("gif" to MediaKind.Animation) +
        listOf(
            "mp4", "m4v", "mkv", "webm", "3gp", "3g2", "mov", "avi", "ts", "mts", "m2ts", "mpg", "mpeg", "wmv", "flv",
        ).associateWith { MediaKind.Video }
