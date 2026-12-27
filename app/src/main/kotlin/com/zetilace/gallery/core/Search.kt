package com.zetilace.gallery.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * One word of a search. It matches items with [text], in lower case, in the name of the file or its folder, and those
 * of the kinds, months or year that it stands for.
 */
data class SearchTerm(
    val text: String,
    val kinds: Set<MediaKind> = emptySet(),
    val months: Set<Month> = emptySet(),
    val year: Int? = null,
)

/** Names of months and kinds are understood in English, Indonesian and the language of [locale]. */
internal fun searchTerms(query: String, locale: Locale): List<SearchTerm> {
    val words = query.lowercase(Locale.ROOT).split(' ', '\n', '\t').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val months = monthNames(locale)
    return words.map { word ->
        // Shorter words are the beginning of too many names.
        val isName = word.length >= NAME_LENGTH
        SearchTerm(
            text = word,
            kinds = KINDS.filterKeys { isName && it.startsWith(word) }.values.flatten().toSet(),
            months = months.filterValues { names -> isName && names.any { it.startsWith(word) } }.keys,
            year = word.toIntOrNull()?.takeIf { word.length == 4 && it in YEARS },
        )
    }
}

/** As read by `read_terms` in `search.rs`. */
internal fun writeTerms(terms: List<SearchTerm>): ByteArray {
    val texts = terms.map { it.text.encodeToByteArray() }
    val buffer = ByteBuffer.allocate(texts.sumOf { it.size + 7 }).order(ByteOrder.LITTLE_ENDIAN)
    terms.zip(texts) { term, text ->
        buffer.put(term.kinds.fold(0) { bits, kind -> bits or (1 shl kind.ordinal) }.toByte())
        buffer.putShort(term.months.fold(0) { bits, month -> bits or (1 shl month.ordinal) }.toShort())
        buffer.putShort((term.year ?: 0).toShort())
        buffer.putShort(text.size.toShort())
        buffer.put(text)
    }
    return buffer.array()
}

private fun monthNames(locale: Locale): Map<Month, List<String>> {
    val locales = setOf(Locale.ENGLISH, Locale.forLanguageTag("id"), locale)
    return Month.entries.associateWith { month ->
        // Some languages use another form next to a day.
        locales.flatMap { language ->
            listOf(TextStyle.FULL, TextStyle.FULL_STANDALONE)
                .map { month.getDisplayName(it, language).lowercase(language) }
        }
    }
}

private const val NAME_LENGTH = 3
private val YEARS = 1900..2100
private val PHOTOS = setOf(MediaKind.Photo, MediaKind.Animation)
private val KINDS = mapOf(
    "photos" to PHOTOS,
    "pictures" to PHOTOS,
    "images" to PHOTOS,
    "foto" to PHOTOS,
    "gambar" to PHOTOS,
    "videos" to setOf(MediaKind.Video),
    "gif" to setOf(MediaKind.Animation),
    "animations" to setOf(MediaKind.Animation),
    "animasi" to setOf(MediaKind.Animation),
)
