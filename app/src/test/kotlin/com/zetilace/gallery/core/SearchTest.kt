package com.zetilace.gallery.core

import java.time.Month
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    private fun term(word: String, locale: Locale = Locale.ENGLISH) = searchTerms(word, locale).single()

    /** The same bytes are used by a test in `search.rs`. */
    @Test
    fun `terms match Rust`() {
        val terms = listOf(
            SearchTerm(
                text = "\u00e9",
                kinds = setOf(MediaKind.Video, MediaKind.Animation),
                months = setOf(Month.JANUARY, Month.DECEMBER),
                year = 2026,
            ),
            SearchTerm("x"),
        )
        assertArrayEquals("060108ea070200c3a90000000000010078".hexToByteArray(), writeTerms(terms))
        assertArrayEquals(ByteArray(0), writeTerms(emptyList()))
    }

    @Test
    fun `words are separate terms in lower case`() {
        assertEquals(listOf("img", "beach"), searchTerms("  IMG   Beach ", Locale.ENGLISH).map { it.text })
        assertEquals(emptyList<SearchTerm>(), searchTerms("  ", Locale.ENGLISH))
    }

    @Test
    fun `months are known in English, Indonesian and the current language`() {
        assertEquals(setOf(Month.AUGUST), term("august").months)
        assertEquals(setOf(Month.AUGUST), term("agustus").months)
        assertEquals(setOf(Month.MARCH), term("mar").months)
        assertEquals(setOf(Month.OCTOBER), term("oktober", Locale.GERMAN).months)
        assertEquals(emptySet<Month>(), term("ma").months)
    }

    @Test
    fun `kinds have several names`() {
        assertEquals(setOf(MediaKind.Video), term("video").kinds)
        assertEquals(setOf(MediaKind.Photo, MediaKind.Animation), term("foto").kinds)
        assertEquals(setOf(MediaKind.Photo, MediaKind.Animation), term("photo").kinds)
        assertEquals(setOf(MediaKind.Animation), term("gif").kinds)
        assertEquals(emptySet<MediaKind>(), term("videography").kinds)
    }

    @Test
    fun `only four digits can be a year`() {
        assertEquals(2024, term("2024").year)
        assertEquals(null, term("0024").year)
        assertEquals(null, term("20240101").year)
        assertEquals(null, term("3000").year)
    }
}
