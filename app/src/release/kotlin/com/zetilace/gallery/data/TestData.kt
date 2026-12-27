package com.zetilace.gallery.data

import android.content.Context
import com.zetilace.gallery.core.MediaLibrary
import java.io.File

/** Only debug builds have test data. */
@Suppress("UNUSED_PARAMETER")
internal object TestData {
    fun isOn(context: Context): Boolean = false
    fun volumes(context: Context): List<File> = emptyList()
    fun fill(context: Context, library: MediaLibrary) = Unit
    fun storeId(id: Long): Long = id
}
