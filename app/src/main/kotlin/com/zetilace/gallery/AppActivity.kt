package com.zetilace.gallery

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zetilace.gallery.data.Language
import com.zetilace.gallery.data.ThemeChoice
import com.zetilace.gallery.data.languageOverride
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** Applies the theme and the language from the settings. */
abstract class AppActivity : ComponentActivity() {
    protected val container by lazy { (application as GalleryApp).container }
    private var language = Language.System
    private var isShown = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // [application] is not set yet.
        val settings = (base.applicationContext as GalleryApp).container.settings.settings.value ?: return
        language = settings.language
        languageOverride(language)?.let(::applyOverrideConfiguration)
    }

    /** Stays empty until the settings are read. */
    protected fun setThemedContent(content: @Composable () -> Unit) = setContent {
        val loaded by container.settings.settings.collectAsStateWithLifecycle()
        val settings = loaded ?: return@setContent
        // The settings were not read when this activity started, or have changed since.
        if (Build.VERSION.SDK_INT < 33 && settings.language != language) {
            LaunchedEffect(Unit) { recreate() }
            // What is on screen has to stay, because its state is saved for the next activity.
            if (!isShown) return@setContent
        }
        SideEffect { isShown = true }
        val isDark = when (settings.theme) {
            ThemeChoice.System -> isSystemInDarkTheme()
            ThemeChoice.Light -> false
            ThemeChoice.Dark -> true
        }
        ZetilaceTheme(isDark) {
            val background = ZetilaceTheme.colors.background
            DisposableEffect(isDark) {
                window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
                enableEdgeToEdge(
                    SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark },
                    SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { isDark },
                )
                onDispose {}
            }
            content()
        }
    }

    private companion object {
        /** The defaults of [enableEdgeToEdge], for navigation bars with buttons. */
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
