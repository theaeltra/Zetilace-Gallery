package com.zetilace.gallery.ui.files

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zetilace.gallery.R
import com.zetilace.gallery.data.CardAccess
import com.zetilace.gallery.ui.theme.ZetilaceTheme

/** Explains the question of the system before it is opened. Shows nothing if no card is waiting for permission. */
@Composable
internal fun CardDialog(access: CardAccess) {
    // Outside of the condition, because the answer arrives when the dialog may be gone.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        access.onResult(it.data?.data)
    }
    val request by access.request.collectAsStateWithLifecycle()
    val asked = request ?: return
    AlertDialog(
        onDismissRequest = access::refuse,
        confirmButton = {
            DialogButton(R.string.conflict_continue) {
                try {
                    launcher.launch(access.intent(asked))
                } catch (_: ActivityNotFoundException) {
                    access.onResult(null)
                }
            }
        },
        dismissButton = { DialogButton(R.string.cancel, onClick = access::refuse) },
        title = { Text(stringResource(R.string.card_title, asked.label)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (asked.wasWrong) {
                    Text(
                        stringResource(R.string.card_wrong, asked.label),
                        color = ZetilaceTheme.colors.danger,
                        style = ZetilaceTheme.typography.body,
                    )
                }
                Text(stringResource(R.string.card_text, asked.label), style = ZetilaceTheme.typography.body)
            }
        },
    )
}
