package com.zetilace.gallery.ui.permission

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.currentMediaAccess
import com.zetilace.gallery.data.runtimePermissions

/** Ways to get access to media. The result is picked up when the activity resumes. */
class AccessRequester(
    /** Android no longer shows the permission dialog. */
    val isBlocked: Boolean,
    val allowAll: () -> Unit,
    /** Asks for permission to view only. Null before Android 11, which has no such choice. */
    val viewOnly: (() -> Unit)?,
    val openSettings: () -> Unit,
)

@Composable
fun rememberAccessRequester(): AccessRequester {
    val activity = checkNotNull(LocalActivity.current)
    var isBlocked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        isBlocked = currentMediaAccess(activity) == MediaAccess.None &&
            !activity.shouldShowRequestPermissionRationale(readPermission())
    }
    val askRuntime = { launcher.launch(runtimePermissions()) }
    val hasFileAccess = Build.VERSION.SDK_INT >= 30
    return AccessRequester(
        isBlocked = isBlocked,
        allowAll = { if (Build.VERSION.SDK_INT >= 30) openFileAccessSettings(activity) else askRuntime() },
        viewOnly = if (hasFileAccess) askRuntime else null,
        openSettings = {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, activity.packageUri))
        },
    )
}

private fun readPermission(): String =
    if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

@RequiresApi(30)
private fun openFileAccessSettings(activity: Activity) {
    try {
        activity.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, activity.packageUri),
        )
    } catch (_: ActivityNotFoundException) {
        activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
    }
}

private val Context.packageUri: Uri get() = Uri.fromParts("package", packageName, null)
