package com.zetilace.gallery.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.ui.theme.ZetilaceTheme

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    isEnabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = isEnabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = ZetilaceTheme.colors.accent,
            contentColor = ZetilaceTheme.colors.onAccent,
        ),
    ) {
        Text(text, style = ZetilaceTheme.typography.body, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = ZetilaceTheme.colors.textPrimary),
    ) {
        Text(text, style = ZetilaceTheme.typography.body, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun BarButton(icon: ImageVector, @StringRes label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(label),
            tint = ZetilaceTheme.colors.textPrimary,
        )
    }
}
