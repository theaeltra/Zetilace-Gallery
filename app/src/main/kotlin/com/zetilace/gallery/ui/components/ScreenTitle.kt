package com.zetilace.gallery.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.icons.ZetilaceIcons
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** The large title at the top of a screen, as wide as the screen. */
@Composable
fun ScreenTitle(
    title: String,
    onBack: (() -> Unit)? = null,
    start: Dp = if (onBack == null) 16.dp else 4.dp,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = start, top = 8.dp, end = 4.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) BarButton(ZetilaceIcons.Back, R.string.viewer_back, onBack)
        Text(
            text = title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = ZetilaceTheme.typography.screenTitle,
            color = ZetilaceTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}
