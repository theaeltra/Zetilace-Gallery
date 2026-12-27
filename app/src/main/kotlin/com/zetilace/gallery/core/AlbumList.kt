package com.zetilace.gallery.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A folder with media. Its cover is the item at the same position in [AlbumList.covers]. */
data class Album(val folder: FolderRef, val count: Int)

/** All folders with media, by volume and then by name. [roots] maps volume names to their paths. */
class AlbumList(val albums: List<Album>, val covers: MediaItems, val roots: Map<String, String>)

/** Reads the format described at `write_albums` in `wire.rs`. */
internal fun readAlbums(bytes: ByteArray): AlbumList {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val volumes = List(data.getShort().toInt() and 0xFFFF) { data.readText() to data.readText() }
    val size = data.getInt()
    val covers = ByteBuffer.allocate(size * MediaItems.LENGTH)
    val record = ByteArray(MediaItems.LENGTH)
    val items = MediaItems(covers, size)
    val albums = List(size) { at ->
        data.get(record)
        covers.put(record)
        val count = data.getInt()
        Album(FolderRef(volumes[items.volume(at)].first, data.readText()), count)
    }
    return AlbumList(albums, items, volumes.toMap())
}

/** UTF-8 with a 16-bit length in front. */
internal fun ByteBuffer.readText(): String {
    val bytes = ByteArray(getShort().toInt() and 0xFFFF)
    get(bytes)
    return bytes.decodeToString()
}
