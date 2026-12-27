package com.zetilace.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.zetilace.gallery.ui.albums.AlbumsViewModel
import com.zetilace.gallery.ui.files.FilesViewModel
import com.zetilace.gallery.ui.home.HomeScreen
import com.zetilace.gallery.ui.library.LibraryViewModel
import com.zetilace.gallery.ui.theme.ZetilaceTheme
import com.zetilace.gallery.ui.trash.TrashViewModel

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as GalleryApp).container }
    private val models = lazy {
        viewModelFactory {
            initializer { LibraryViewModel(container.media, container.settings, createSavedStateHandle()) }
            initializer { AlbumsViewModel(container.media, container.albums, container.settings) }
            initializer { FilesViewModel(container.media, container.jobs, container.albums, container.cardAccess) }
            initializer { TrashViewModel(container.media, container.jobs) }
        }
    }
    private val library: LibraryViewModel by viewModels { models.value }
    private val albums: AlbumsViewModel by viewModels { models.value }
    private val files: FilesViewModel by viewModels { models.value }
    private val trash: TrashViewModel by viewModels { models.value }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ZetilaceTheme { HomeScreen(library, albums, files, trash, container.settings) }
        }
    }

    override fun onStart() {
        super.onStart()
        container.media.onStart()
    }

    override fun onResume() {
        super.onResume()
        container.media.refresh()
    }

    override fun onStop() {
        container.media.onStop()
        super.onStop()
    }
}
