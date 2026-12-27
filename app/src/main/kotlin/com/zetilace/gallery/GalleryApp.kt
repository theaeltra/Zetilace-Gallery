package com.zetilace.gallery

import android.app.Application
import android.content.Context
import com.zetilace.gallery.data.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GalleryApp : Application() {
    val container by lazy { AppContainer(this) }
}

/** Objects that live as long as the process. */
class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val media = MediaRepository(context, scope)
}
