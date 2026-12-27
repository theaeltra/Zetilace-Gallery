package com.zetilace.gallery

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.zetilace.gallery.data.AlbumRepository
import com.zetilace.gallery.data.CardAccess
import com.zetilace.gallery.data.CardDocuments
import com.zetilace.gallery.data.FileJobs
import com.zetilace.gallery.data.FolderStore
import com.zetilace.gallery.data.MediaRepository
import com.zetilace.gallery.data.PhotoEditor
import com.zetilace.gallery.data.ScanLog
import com.zetilace.gallery.data.SettingsStore
import com.zetilace.gallery.data.imageLoader
import com.zetilace.gallery.root.RootFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GalleryApp : Application(), SingletonImageLoader.Factory {
    val container by lazy { AppContainer(this) }

    override fun newImageLoader(context: Context): ImageLoader = imageLoader(context)
}

/** Objects that live as long as the process. */
class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(context, scope)
    private val folders = FolderStore(context)
    val media = MediaRepository(context, scope)
    private val scans = ScanLog(context, media)
    private val cards = CardDocuments(context)
    val cardAccess = CardAccess(context, scope, cards)
    val jobs = FileJobs(context, scope, media, scans, cards)
    val albums = AlbumRepository(context, scope, media, folders, scans, cards, cardAccess)
    val editor = PhotoEditor(context, jobs)
    val root = RootFiles(context, scope, settings, jobs)
}
