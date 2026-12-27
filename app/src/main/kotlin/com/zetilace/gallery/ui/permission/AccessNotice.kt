package com.zetilace.gallery.ui.permission

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** Explains what is missing without full access. Shows nothing otherwise. */
@Composable
fun AccessNotice(access: MediaAccess, requester: AccessRequester, modifier: Modifier = Modifier) {
    if (access != MediaAccess.Partial && access != MediaAccess.ReadOnly) return
    val isPartial = access == MediaAccess.Partial
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ZetilaceTheme.colors.surfaceSubtle, RoundedCornerShape(12.dp))
            .padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 4.dp),
    ) {
        Text(
            text = stringResource(
                if (isPartial) R.string.access_partial_notice else R.string.access_read_only_notice,
            ),
            modifier = Modifier.padding(end = 12.dp),
            style = ZetilaceTheme.typography.body,
            color = ZetilaceTheme.colors.textPrimary,
        )
        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (isPartial && requester.viewOnly != null) {
                QuietButton(stringResource(R.string.access_pick_more), requester.viewOnly, Modifier)
            }
            QuietButton(stringResource(R.string.access_allow), requester.allowAll, Modifier)
        }
    }
}
