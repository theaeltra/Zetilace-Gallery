package com.zetilace.gallery.core

import java.io.Serializable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneId

/** Order matches `nativeViewOpen`. */
enum class SortBy { Taken, Modified, Name, Size }

/** Order matches `nativeViewOpen`. */
enum class MediaFilter { All, Photos, Videos, Favorites }

/** A folder or file by its path relative to the volume. The root of the volume has an empty path. */
data class FolderRef(val volume: String, val path: String) : Serializable {
    val name: String get() = path.substringAfterLast('/')
}

/** Without a [folder], everything outside of hidden folders is shown. Items have to match all terms of [search]. */
data class LibraryQuery(
    val sortBy: SortBy = SortBy.Taken,
    val descending: Boolean = true,
    val filter: MediaFilter = MediaFilter.All,
    val folder: FolderRef? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
    val search: List<SearchTerm> = emptyList(),
)

/** Items in display order, as written by `wire.rs`. */
class MediaItems internal constructor(buffer: ByteBuffer, val size: Int) {
    private val data = buffer.order(ByteOrder.LITTLE_ENDIAN)

    /** Unique only within a volume. */
    fun id(at: Int): Long = data.getLong(at * LENGTH)
    fun modifiedS(at: Int): Long = data.getLong(at * LENGTH + 8)
    fun durationMs(at: Int): Int = data.getInt(at * LENGTH + 20)
    fun folder(at: Int): Int = data.getInt(at * LENGTH + 24)
    fun volume(at: Int): Int = data.getShort(at * LENGTH + 28).toInt() and 0xFFFF
    fun kind(at: Int): MediaKind = MediaKind.entries[data.get(at * LENGTH + 30).toInt()]
    fun quarterTurns(at: Int): Int = data.get(at * LENGTH + 31).toInt() and 3
    fun isFavorite(at: Int): Boolean = data.get(at * LENGTH + 31).toInt() and FAVORITE != 0
    internal fun snapshotIndex(at: Int): Int = data.getInt(at * LENGTH + 16)

    internal companion object {
        const val LENGTH = 32
        private const val FAVORITE = 4
    }
}

/** A header or up to one row of items. */
@JvmInline
value class GridRow(private val packed: Long) {
    val isHeader: Boolean get() = packed and HEADER != 0L
    val section: Int get() = packed.toInt()
    val start: Int get() = packed.toInt()
    val count: Int get() = (packed ushr 32).toInt()

    private companion object {
        const val HEADER = 1L shl 62
    }
}

/** Days with their items: pairs of the day and a packed range. */
class Sections internal constructor(private val packed: LongArray) {
    val size: Int get() = packed.size / 2

    /** Days since 1970-01-01, or null if the order is not by date. */
    fun day(at: Int): Long? = packed[at * 2].takeIf { it != NO_DAY }
    fun start(at: Int): Int = packed[at * 2 + 1].toInt()
    fun count(at: Int): Int = (packed[at * 2 + 1] ushr 32).toInt()

    private companion object {
        const val NO_DAY = Long.MIN_VALUE
    }
}

/** A sorted and filtered look at one snapshot of the library. Later changes do not affect it. */
class LibraryView private constructor(private val handle: Long) : AutoCloseable {
    val items: MediaItems
    val sections: Sections

    /** Names of the volumes that [MediaItems.volume] refers to. */
    val volumes: List<String>

    init {
        val size = NativeCore.nativeViewSize(handle)
        val buffer = ByteBuffer.allocateDirect(size * MediaItems.LENGTH)
        NativeCore.nativeViewItems(handle, buffer)
        items = MediaItems(buffer, size)
        sections = Sections(NativeCore.nativeViewSections(handle))
        volumes = NativeCore.nativeViewVolumes(handle).decodeToString().split('\n')
    }

    /** Each value is a [GridRow]. */
    fun rows(columns: Int): LongArray = NativeCore.nativeViewRows(handle, columns)

    fun path(at: Int): String =
        NativeCore.nativeViewPath(handle, items.snapshotIndex(at)).decodeToString()

    override fun close() = NativeCore.nativeViewClose(handle)

    internal companion object {
        fun open(library: Long, user: Long, query: LibraryQuery): LibraryView = LibraryView(
            NativeCore.nativeViewOpen(
                library,
                user,
                query.sortBy.ordinal,
                query.descending,
                query.filter.ordinal,
                query.folder?.volume?.encodeToByteArray(),
                query.folder?.path?.encodeToByteArray(),
                zoneOffsets(query.zone),
                writeTerms(query.search),
            ),
        )
    }
}

/** Every UTC offset of the zone with the time it starts, as `from ms, offset ms` pairs. */
internal fun zoneOffsets(zone: ZoneId): LongArray {
    val rules = zone.rules
    val pairs = mutableListOf(Long.MIN_VALUE, rules.getOffset(FIRST).totalSeconds * 1000L)
    var transition = rules.nextTransition(FIRST)
    while (transition != null && transition.instant < LAST) {
        pairs += transition.instant.toEpochMilli()
        pairs += transition.offsetAfter.totalSeconds * 1000L
        transition = rules.nextTransition(transition.instant)
    }
    return pairs.toLongArray()
}

private val FIRST = Instant.parse("1900-01-01T00:00:00Z")
private val LAST = Instant.parse("2100-01-01T00:00:00Z")
