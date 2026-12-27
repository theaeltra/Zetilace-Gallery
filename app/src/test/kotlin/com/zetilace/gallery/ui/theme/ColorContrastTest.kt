package com.zetilace.gallery.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorContrastTest {
    @Test
    fun textMeetsMinimumContrast() {
        for (colors in listOf(LightColors, DarkColors)) {
            for (background in listOf(colors.background, colors.surface)) {
                assertContrast(colors.textPrimary, background)
                assertContrast(colors.textSecondary, background)
                assertContrast(colors.danger, background)
            }
            assertContrast(colors.onAccent, colors.accent)
        }
    }

    private fun assertContrast(foreground: Color, background: Color) {
        val light = maxOf(foreground.luminance(), background.luminance())
        val dark = minOf(foreground.luminance(), background.luminance())
        val ratio = (light + 0.05f) / (dark + 0.05f)
        assertTrue("$foreground on $background is $ratio", ratio >= 4.5f)
    }
}
