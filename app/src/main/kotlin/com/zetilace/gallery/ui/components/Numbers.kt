package com.zetilace.gallery.ui.components

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import java.text.NumberFormat

/** The plural for [count], with the formatted count in front of [args]. */
@Composable
fun countText(@PluralsRes text: Int, count: Int, vararg args: Any): String {
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(count, locale) { NumberFormat.getIntegerInstance(locale).format(count) }
    return pluralStringResource(text, count, number, *args)
}
