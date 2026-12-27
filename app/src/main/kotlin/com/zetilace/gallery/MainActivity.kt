package com.zetilace.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.zetilace.gallery.ui.library.LibraryRoute
import com.zetilace.gallery.ui.library.LibraryViewModel
import com.zetilace.gallery.ui.theme.ZetilaceTheme

class MainActivity : ComponentActivity() {
    private val media by lazy { (application as GalleryApp).container.media }
    private val library: LibraryViewModel by viewModels {
        viewModelFactory { initializer { LibraryViewModel(media) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ZetilaceTheme { LibraryRoute(library) }
        }
    }

    override fun onStart() {
        super.onStart()
        media.onStart()
    }

    override fun onResume() {
        super.onResume()
        media.refresh()
    }

    override fun onStop() {
        media.onStop()
        super.onStop()
    }
}
