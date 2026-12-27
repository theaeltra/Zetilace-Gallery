package com.zetilace.gallery.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class ZetilaceColors(
    val background: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val viewerBackground: Color,
)

/** Text and icons on top of photos, the same in both themes. */
val OnPhoto = Color(0xFFFFFFFF)

/** Fades in behind [OnPhoto] so that it stays readable on bright photos. */
val PhotoScrim = Color(0x99000000)

val LightColors = ZetilaceColors(
    background = Color(0xFFFAF9F5),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFE8DFD5),
    textPrimary = Color(0xFF141413),
    textSecondary = Color(0xFF5C5A55),
    accent = Color(0xFFD97757),
    onAccent = Color(0xFF141413),
    danger = Color(0xFFB84A39),
    viewerBackground = Color(0xFFFAF9F5),
)

val DarkColors = ZetilaceColors(
    background = Color(0xFF141413),
    surface = Color(0xFF1C1B19),
    surfaceSubtle = Color(0xFF2C2A27),
    textPrimary = Color(0xFFFAF9F5),
    textSecondary = Color(0xFFA39F96),
    accent = Color(0xFFD97757),
    onAccent = Color(0xFF141413),
    danger = Color(0xFFE0705E),
    viewerBackground = Color(0xFF000000),
)
