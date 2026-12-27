package com.zetilace.gallery.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.zetilace.gallery.R
import com.zetilace.gallery.ViewerActivity
import com.zetilace.gallery.core.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

suspend fun shareMedia(context: Context, uri: Uri, kind: MediaKind) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeType(context, uri, kind))
        .putExtra(Intent.EXTRA_STREAM, uri)
    // The permission to read is granted for the clip only.
    send.clipData = ClipData.newRawUri(null, uri)
    context.choose(send, R.string.viewer_share)
}

suspend fun openMediaWith(context: Context, uri: Uri, kind: MediaKind) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType(context, uri, kind))
    context.choose(view, R.string.viewer_open_with)
}

suspend fun setAsWallpaper(context: Context, uri: Uri, kind: MediaKind) {
    val type = mimeType(context, uri, kind)
    val attach = Intent(Intent.ACTION_ATTACH_DATA)
        .addCategory(Intent.CATEGORY_DEFAULT)
        .setDataAndType(uri, type)
        .putExtra("mimeType", type)
    context.choose(attach, R.string.viewer_wallpaper)
}

private suspend fun mimeType(context: Context, uri: Uri, kind: MediaKind): String = withContext(Dispatchers.IO) {
    try {
        context.contentResolver.getType(uri)
    } catch (_: RuntimeException) {
        null
    } ?: if (kind == MediaKind.Video) "video/*" else "image/*"
}

private fun Context.choose(intent: Intent, title: Int) {
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(intent, getString(title))
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewerActivity::class.java)))
    try {
        startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.viewer_no_app, Toast.LENGTH_LONG).show()
    } catch (_: SecurityException) {
        // The app that sent this file does not allow passing it on.
        Toast.makeText(this, R.string.viewer_no_app, Toast.LENGTH_LONG).show()
    }
}
