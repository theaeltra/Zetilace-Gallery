package com.zetilace.gallery.ui.viewer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zetilace.gallery.R
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.MediaDetails
import com.zetilace.gallery.data.PhotoDetails
import com.zetilace.gallery.data.loadDetails
import com.zetilace.gallery.data.loadPhotoDetails
import com.zetilace.gallery.ui.components.QuietButton
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InfoSheet(item: ViewerItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var details by remember(item) { mutableStateOf<MediaDetails?>(null) }
    var photo by remember(item) { mutableStateOf<PhotoDetails?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var wasDenied by remember { mutableStateOf(false) }
    LaunchedEffect(item, attempt) {
        details = loadDetails(context, item.uri)
        photo = if (item.kind == MediaKind.Video) PhotoDetails() else loadPhotoDetails(context, item.uri)
    }
    val locationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        wasDenied = !it
        attempt++
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // With a half open state, going back from the full sheet would not close it.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = ZetilaceTheme.colors.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.viewer_info),
                modifier = Modifier.semantics { heading() },
                style = ZetilaceTheme.typography.sectionTitle,
                color = ZetilaceTheme.colors.textPrimary,
            )
            val rows = details?.let { detailRows(context, it, photo) } ?: return@Column
            rows.forEach { (label, value) -> InfoRow(label, value) }
            val needsLocationAccess = photo?.needsLocationAccess == true
            if (rows.isEmpty() && photo != null && !needsLocationAccess) InfoText(R.string.info_empty)
            if (needsLocationAccess && wasDenied) {
                InfoText(R.string.info_location_denied)
                QuietButton(stringResource(R.string.access_open_settings), onClick = { openAppSettings(context) })
            } else if (needsLocationAccess) {
                QuietButton(
                    text = stringResource(R.string.info_show_location),
                    onClick = { locationRequest.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
                )
            }
        }
    }
}

private fun detailRows(
    context: Context,
    details: MediaDetails,
    photo: PhotoDetails?,
): List<Pair<Int, String>> = buildList {
    details.name?.let { add(R.string.info_name to it) }
    details.folder?.let { add(R.string.info_folder to it) }
    details.sizeBytes?.let { add(R.string.info_size to Formatter.formatFileSize(context, it)) }
    if (details.width != null && details.height != null) {
        add(R.string.info_resolution to "${details.width} × ${details.height}")
    }
    details.dateMs?.let {
        val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME
        add(R.string.info_date to DateUtils.formatDateTime(context, it, flags))
    }
    photo?.camera?.let { add(R.string.info_camera to it) }
    if (photo?.latitude != null && photo.longitude != null) {
        // Always with a decimal point, so that maps understand the copied text.
        add(R.string.info_location to String.format(Locale.ROOT, "%.5f, %.5f", photo.latitude, photo.longitude))
    }
}

@Composable
private fun InfoRow(@StringRes label: Int, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(
            text = stringResource(label),
            style = ZetilaceTheme.typography.caption,
            color = ZetilaceTheme.colors.textSecondary,
        )
        SelectionContainer {
            Text(text = value, style = ZetilaceTheme.typography.body, color = ZetilaceTheme.colors.textPrimary)
        }
    }
}

@Composable
private fun InfoText(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        style = ZetilaceTheme.typography.body,
        color = ZetilaceTheme.colors.textSecondary,
    )
}

private fun openAppSettings(context: Context) {
    val app = Uri.fromParts("package", context.packageName, null)
    try {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    } catch (_: ActivityNotFoundException) {
        // Nothing else can be offered on a device without this screen.
    }
}
