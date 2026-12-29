package com.zetilace.gallery.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** A button that opens a menu. The content gets a function that closes it. */
@Composable
fun MoreMenu(content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box(Modifier.size(48.dp)) {
        BarButton(ZetilaceIcons.More, R.string.viewer_more) { isOpen = true }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            content { isOpen = false }
        }
    }
}

@Composable
fun MenuTitle(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 4.dp).semantics { heading() },
        style = ZetilaceTheme.typography.caption,
        color = ZetilaceTheme.colors.textSecondary,
    )
}

/** [isChecked] is null for a plain action. */
@Composable
fun MenuItem(@StringRes label: Int, isChecked: Boolean? = null, onClick: () -> Unit) =
    MenuItem(stringResource(label), isChecked, onClick)

@Composable
fun MenuItem(label: String, isChecked: Boolean? = null, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = ZetilaceTheme.typography.body,
                color = ZetilaceTheme.colors.textPrimary,
            )
        },
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).semantics { if (isChecked != null) selected = isChecked },
        trailingIcon = {
            if (isChecked == true) {
                Icon(ZetilaceIcons.Check, contentDescription = null, tint = ZetilaceTheme.colors.accent)
            }
        },
    )
}
