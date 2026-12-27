package com.zetilace.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.core.NativeCore
import com.zetilace.gallery.ui.theme.ZetilaceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ZetilaceTheme {
                val core by produceState<Result<String>?>(null) { value = NativeCore.load() }
                StartScreen(core)
            }
        }
    }
}

@Composable
private fun StartScreen(core: Result<String>?) {
    val status = when {
        core == null -> stringResource(R.string.core_loading)
        core.isSuccess -> stringResource(R.string.core_ready, core.getOrThrow())
        else -> stringResource(R.string.core_failed)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .safeDrawingPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = ZetilaceTheme.typography.screenTitle,
            color = ZetilaceTheme.colors.textPrimary,
        )
        Text(
            text = status,
            style = ZetilaceTheme.typography.body,
            color = ZetilaceTheme.colors.textSecondary,
        )
    }
}
