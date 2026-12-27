package com.zetilace.gallery.data

import android.content.Context
import com.zetilace.gallery.core.MediaLibrary

/** Only debug builds have test data. */
@Suppress("UNUSED_PARAMETER")
internal object TestData {
    fun isOn(context: Context): Boolean = false
    fun fill(context: Context, library: MediaLibrary) = Unit
    fun storeId(id: Long): Long = id
}
