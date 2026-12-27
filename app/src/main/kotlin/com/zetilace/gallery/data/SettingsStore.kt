package com.zetilace.gallery.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.zetilace.gallery.core.SortBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AlbumOrder { Name, Newest, Count }

enum class ThemeChoice { System, Light, Dark }

@Immutable
data class Settings(
    val sortBy: SortBy = SortBy.Taken,
    val isDescending: Boolean = true,
    val albumOrder: AlbumOrder = AlbumOrder.Name,
    val theme: ThemeChoice = ThemeChoice.System,
    /** Only used before Android 13, see [currentLanguage]. */
    val language: Language = Language.System,
    val isRootOn: Boolean = false,
)

class SettingsStore(context: Context, private val scope: CoroutineScope) {
    private val preferences by lazy { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val _settings = MutableStateFlow<Settings?>(null)

    /** Null until they are read. */
    val settings: StateFlow<Settings?> = _settings.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { _settings.value = read() }
    }

    fun change(transform: (Settings) -> Settings) {
        _settings.update { it?.let(transform) }
        scope.launch(Dispatchers.IO) { write() }
    }

    private fun read(): Settings {
        val default = Settings()
        return Settings(
            sortBy = preferences.getEnum(SORT_BY, default.sortBy),
            isDescending = preferences.getBoolean(DESCENDING, default.isDescending),
            albumOrder = preferences.getEnum(ALBUM_ORDER, default.albumOrder),
            theme = preferences.getEnum(THEME, default.theme),
            language = preferences.getEnum(LANGUAGE, default.language),
            isRootOn = preferences.getBoolean(ROOT, default.isRootOn),
        )
    }

    /** Always the latest, because writes can overtake each other. */
    @Synchronized
    private fun write() {
        val settings = _settings.value ?: return
        preferences.edit {
            putString(SORT_BY, settings.sortBy.name)
            putBoolean(DESCENDING, settings.isDescending)
            putString(ALBUM_ORDER, settings.albumOrder.name)
            putString(THEME, settings.theme.name)
            putString(LANGUAGE, settings.language.name)
            putBoolean(ROOT, settings.isRootOn)
        }
    }

    private companion object {
        const val SORT_BY = "sortBy"
        const val DESCENDING = "descending"
        const val ALBUM_ORDER = "albumOrder"
        const val THEME = "theme"
        const val LANGUAGE = "language"
        const val ROOT = "root"
    }
}

private inline fun <reified T : Enum<T>> SharedPreferences.getEnum(key: String, default: T): T {
    val name = getString(key, null)
    return enumValues<T>().find { it.name == name } ?: default
}
