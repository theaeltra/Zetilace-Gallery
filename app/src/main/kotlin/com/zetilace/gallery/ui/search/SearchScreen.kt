package com.zetilace.gallery.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.components.BarButton
import com.zetilace.gallery.ui.components.stableInsets
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.library.LibraryGridState
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** A search field above [results], or above a hint while there is nothing to search for. */
@Composable
internal fun SearchScreen(
    text: String,
    gridState: LibraryGridState,
    onText: (String) -> Unit,
    results: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (text.isEmpty()) field.requestFocus() }
    // Makes room for the results once the user looks at them.
    LaunchedEffect(gridState) {
        gridState.list.interactionSource.interactions.collect { if (it is DragInteraction.Start) focus.clearFocus() }
    }
    val change = { new: String ->
        onText(new)
        gridState.list.requestScrollToItem(0)
    }
    Column(Modifier.fillMaxSize().background(ZetilaceTheme.colors.background)) {
        OutlinedTextField(
            value = text,
            onValueChange = change,
            modifier = Modifier
                .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .focusRequester(field),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(ZetilaceIcons.Search, contentDescription = null) },
            trailingIcon = if (text.isEmpty()) {
                null
            } else {
                {
                    BarButton(ZetilaceIcons.Close, R.string.search_clear) {
                        change("")
                        field.requestFocus()
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )
        Box(Modifier.weight(1f).consumeWindowInsets(stableInsets.only(WindowInsetsSides.Top))) {
            if (text.isBlank()) {
                Text(
                    text = stringResource(R.string.search_help),
                    modifier = Modifier
                        .windowInsetsPadding(stableInsets.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    style = ZetilaceTheme.typography.body,
                    color = ZetilaceTheme.colors.textSecondary,
                )
            } else {
                results()
            }
        }
    }
}
