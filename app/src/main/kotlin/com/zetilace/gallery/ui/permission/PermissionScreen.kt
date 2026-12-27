package com.zetilace.gallery.ui.permission

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.components.PrimaryButton
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.theme.ZetilaceTheme

@Composable
fun PermissionScreen(requester: AccessRequester) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier
                .size(120.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(colorResource(R.color.icon_background)),
        )
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = ZetilaceTheme.typography.screenTitle,
                color = ZetilaceTheme.colors.textPrimary,
            )
            Text(
                text = stringResource(
                    if (requester.isBlocked) R.string.access_blocked else R.string.access_explanation,
                ),
                style = ZetilaceTheme.typography.body,
                color = ZetilaceTheme.colors.textSecondary,
            )
        }
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // File access has its own settings page, which works even if the dialog is blocked.
            if (!requester.isBlocked || requester.viewOnly != null) {
                PrimaryButton(stringResource(R.string.access_allow), requester.allowAll)
            }
            when {
                requester.isBlocked ->
                    QuietButton(stringResource(R.string.access_open_settings), requester.openSettings)
                requester.viewOnly != null ->
                    QuietButton(stringResource(R.string.access_view_only), requester.viewOnly)
            }
        }
    }
}
