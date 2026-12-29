package com.zetilace.gallery.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.zetilace.gallery.BuildConfig
import com.zetilace.gallery.R
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.core.NativeCore
import com.zetilace.gallery.data.AlbumEntry
import com.zetilace.gallery.data.Language
import com.zetilace.gallery.data.Settings
import com.zetilace.gallery.data.SettingsStore
import com.zetilace.gallery.data.SkipChoices
import com.zetilace.gallery.data.ThemeChoice
import com.zetilace.gallery.data.changeLanguage
import com.zetilace.gallery.data.currentLanguage
import com.zetilace.gallery.ui.albums.AlbumOrderItems
import com.zetilace.gallery.ui.albums.label
import com.zetilace.gallery.ui.components.MenuItem
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.components.ScreenTitle
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.library.SortItems
import com.zetilace.gallery.ui.library.label
import com.zetilace.gallery.ui.locked.LockedViewModel
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** [hidden] are the albums that are not part of the library. */
@Composable
internal fun SettingsScreen(
    settings: Settings,
    store: SettingsStore,
    hidden: List<AlbumEntry>,
    bottomPadding: Dp,
    onShow: (FolderRef) -> Unit,
    onTrash: () -> Unit,
    locked: LockedViewModel,
    onLocked: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .verticalScroll(rememberScrollState())
            .padding(bottom = bottomPadding),
    ) {
        ScreenTitle(stringResource(R.string.settings_title), onBack = onBack)
        Column {
            Section(R.string.settings_look)
            MenuRow(R.string.settings_theme, stringResource(settings.theme.label)) { close ->
                for (choice in ThemeChoice.entries) {
                    MenuItem(choice.label, isChecked = choice == settings.theme) {
                        close()
                        store.change { it.copy(theme = choice) }
                    }
                }
            }
            var language by remember(context, settings) { mutableStateOf(currentLanguage(context, settings)) }
            MenuRow(R.string.settings_language, stringResource(language.label)) { close ->
                for (choice in Language.entries) {
                    MenuItem(choice.label, isChecked = choice == language) {
                        close()
                        if (choice != language) {
                            changeLanguage(context, store, choice)
                            // The activity only starts again if this looks different from before.
                            language = choice
                        }
                    }
                }
            }

            Section(R.string.sort_title)
            MenuRow(R.string.settings_photos, stringResource(settings.sortBy.label)) { close ->
                SortItems(settings, close) { sortBy, isDescending ->
                    store.change { it.copy(sortBy = sortBy, isDescending = isDescending) }
                }
            }
            MenuRow(R.string.albums_title, stringResource(settings.albumOrder.label)) { close ->
                AlbumOrderItems(settings.albumOrder, close) { order -> store.change { it.copy(albumOrder = order) } }
            }

            Section(R.string.settings_video)
            SwitchRow(R.string.settings_auto_play, settings.autoPlay, isEnabled = true) { isOn ->
                store.change { it.copy(autoPlay = isOn) }
            }
            MenuRow(R.string.settings_skip, secondsText(settings.skipSeconds)) { close ->
                for (choice in SkipChoices) {
                    MenuItem(secondsText(choice), isChecked = choice == settings.skipSeconds) {
                        close()
                        store.change { it.copy(skipSeconds = choice) }
                    }
                }
            }
            Note(stringResource(R.string.settings_skip_note))

            Section(R.string.settings_hidden)
            if (hidden.isEmpty()) Note(stringResource(R.string.settings_hidden_none))
            for (album in hidden) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = album.name,
                        modifier = Modifier.weight(1f),
                        style = ZetilaceTheme.typography.body,
                        color = ZetilaceTheme.colors.textPrimary,
                    )
                    QuietButton(stringResource(R.string.album_unhide), { onShow(album.folder) }, Modifier)
                }
            }

            Section(R.string.trash_title)
            SettingRow(stringResource(R.string.settings_trash), value = null, onTrash)

            Section(R.string.root_title)
            Note(stringResource(R.string.root_note))
            SwitchRow(R.string.root_switch, settings.isRootOn, isEnabled = !locked.isAsking, onChange = locked::turn)
            if (settings.isRootOn) {
                SettingRow(stringResource(R.string.locked_title), value = null, onLocked)
                if (locked.wasLost) Note(stringResource(R.string.root_lost))
            } else if (locked.wasRefused) {
                Note(stringResource(R.string.root_refused))
            }

            Section(R.string.settings_about)
            Note(stringResource(R.string.settings_private))
            val source = stringResource(R.string.settings_source_url)
            val noBrowser = stringResource(R.string.settings_no_browser)
            SettingRow(stringResource(R.string.settings_source), source) { openPage(context, source, noBrowser) }
            val core = remember { NativeCore.nativeVersion() }
            Note(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, core))
            Note(stringResource(R.string.settings_libraries))
        }
    }
}

@Composable
private fun secondsText(seconds: Int) = pluralStringResource(R.plurals.settings_seconds, seconds, seconds)

@Composable
private fun Section(@StringRes title: Int) {
    Text(
        text = stringResource(title),
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 4.dp).semantics { heading() },
        style = ZetilaceTheme.typography.sectionTitle,
        color = ZetilaceTheme.colors.textPrimary,
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = ZetilaceTheme.typography.body,
        color = ZetilaceTheme.colors.textSecondary,
    )
}

/** Opens a menu, whose content gets a function that closes it. */
@Composable
private fun MenuRow(
    @StringRes title: Int,
    value: String,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        SettingRow(stringResource(title), value) { isOpen = true }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            menu { isOpen = false }
        }
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, isOn: Boolean, isEnabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = isOn, enabled = isEnabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(title),
            modifier = Modifier.weight(1f),
            style = ZetilaceTheme.typography.body,
            color = ZetilaceTheme.colors.textPrimary,
        )
        Switch(checked = isOn, onCheckedChange = null, enabled = isEnabled)
    }
}

@Composable
private fun SettingRow(title: String, value: String?, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = ZetilaceTheme.typography.body, color = ZetilaceTheme.colors.textPrimary)
        if (value != null) {
            Text(value, style = ZetilaceTheme.typography.caption, color = ZetilaceTheme.colors.textSecondary)
        }
    }
}

private fun openPage(context: Context, page: String, noBrowser: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, noBrowser, Toast.LENGTH_LONG).show()
    }
}

@get:StringRes
private val ThemeChoice.label: Int
    get() = when (this) {
        ThemeChoice.System -> R.string.settings_system
        ThemeChoice.Light -> R.string.theme_light
        ThemeChoice.Dark -> R.string.theme_dark
    }

@get:StringRes
private val Language.label: Int
    get() = when (this) {
        Language.System -> R.string.settings_system
        Language.English -> R.string.language_english
        Language.Indonesian -> R.string.language_indonesian
    }
