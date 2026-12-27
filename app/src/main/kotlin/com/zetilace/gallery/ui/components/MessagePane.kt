package com.zetilace.gallery.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** A screen that has nothing to show but a message. */
@Composable
fun MessagePane(
    title: String,
    text: String,
    bottomPadding: Dp,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    extra: @Composable () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .windowInsetsPadding(
                stableInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            )
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp + bottomPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScreenTitle(title, onBack, actions = actions)
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = text,
                style = ZetilaceTheme.typography.body,
                color = ZetilaceTheme.colors.textSecondary,
            )
            extra()
        }
    }
}
