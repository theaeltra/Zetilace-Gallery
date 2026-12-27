package com.zetilace.gallery.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zetilace.gallery.R
import com.zetilace.gallery.ui.components.PrimaryButton
import com.zetilace.gallery.ui.permission.AccessNotice
import com.zetilace.gallery.ui.permission.AccessRequester
import com.zetilace.gallery.ui.permission.PermissionScreen
import com.zetilace.gallery.ui.permission.rememberAccessRequester
import com.zetilace.gallery.ui.theme.ZetilaceTheme

@Composable
fun LibraryRoute(viewModel: LibraryViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LibraryScreen(state, rememberAccessRequester(), viewModel::retry)
}

@Composable
fun LibraryScreen(state: LibraryUiState, requester: AccessRequester, onRetry: () -> Unit) {
    when (state) {
        LibraryUiState.NeedsAccess -> PermissionScreen(requester)
        LibraryUiState.Loading -> Message(stringResource(R.string.library_loading))
        LibraryUiState.Unsupported -> Message(stringResource(R.string.library_unsupported))
        LibraryUiState.Failed -> Message(stringResource(R.string.library_failed)) {
            PrimaryButton(stringResource(R.string.retry), onRetry)
        }
        is LibraryUiState.Empty -> Message(stringResource(R.string.library_empty)) {
            AccessNotice(state.access, requester)
        }
        is LibraryUiState.Content -> Message(
            pluralStringResource(R.plurals.media_count, state.count, state.count),
        ) {
            AccessNotice(state.access, requester)
        }
    }
}

@Composable
private fun Message(text: String, extra: @Composable () -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ZetilaceTheme.colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.library_title),
            style = ZetilaceTheme.typography.screenTitle,
            color = ZetilaceTheme.colors.textPrimary,
        )
        Text(
            text = text,
            style = ZetilaceTheme.typography.body,
            color = ZetilaceTheme.colors.textSecondary,
        )
        extra()
    }
}
