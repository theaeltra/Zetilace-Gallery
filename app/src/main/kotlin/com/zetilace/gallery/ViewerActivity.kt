package com.zetilace.gallery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.data.Settings
import com.zetilace.gallery.ui.viewer.SingleItem
import com.zetilace.gallery.ui.viewer.ViewerItem
import com.zetilace.gallery.ui.viewer.ViewerScreen
import com.zetilace.gallery.ui.viewer.ViewerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shows one photo or video for another app. It needs no access to other files. */
class ViewerActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        setThemedContent {
            val item by produceState<ViewerItem?>(null, uri) {
                value = ViewerItem(uri, withContext(Dispatchers.IO) { kindOf(intent, uri) }, thumb = null)
            }
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            item?.let {
                val items = remember(it) { SingleItem(it) }
                ViewerScreen(
                    items = { items },
                    state = remember { ViewerState(PagerState { 1 }, isOpen = true) },
                    cellOf = { null },
                    onClosed = ::finish,
                    skipSeconds = (settings ?: Settings()).skipSeconds,
                    autoPlay = true,
                )
            }
        }
    }

    private fun kindOf(intent: Intent, uri: Uri): MediaKind {
        val type = intent.type ?: try {
            contentResolver.getType(uri)
        } catch (_: RuntimeException) {
            null
        }
        // Animations play like photos here, as the decoder finds out by itself.
        return if (type?.startsWith("video/") == true) MediaKind.Video else MediaKind.Photo
    }
}
