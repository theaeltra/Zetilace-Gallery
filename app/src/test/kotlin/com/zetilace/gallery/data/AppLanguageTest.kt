package com.zetilace.gallery.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test
    fun `languages are found by either name of Indonesian`() {
        assertEquals(Language.Indonesian, languageOf(Locale.forLanguageTag("id-ID")))
        @Suppress("DEPRECATION")
        assertEquals(Language.Indonesian, languageOf(Locale("in")))
        assertEquals(Language.English, languageOf(Locale.US))
        assertEquals(Language.System, languageOf(Locale.GERMANY))
        assertEquals(Language.System, languageOf(null))
    }
}
