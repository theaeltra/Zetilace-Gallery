package com.zetilace.gallery.data

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAccessTest {
    private fun access(sdk: Int, vararg granted: String, allFiles: Boolean = false) =
        mediaAccess(sdk, allFiles) { it in granted }

    @Test
    fun `before Android 11 storage permission gives full access`() {
        for (sdk in listOf(26, 29)) {
            assertEquals(MediaAccess.None, access(sdk))
            assertEquals(MediaAccess.ReadOnly, access(sdk, READ_EXTERNAL_STORAGE))
            assertEquals(MediaAccess.Full, access(sdk, READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE))
        }
    }

    @Test
    fun `from Android 11 only file access is full`() {
        for (sdk in listOf(30, 33, 34, 36)) {
            assertEquals(MediaAccess.None, access(sdk))
            assertEquals(MediaAccess.Full, access(sdk, allFiles = true))
        }
        assertEquals(MediaAccess.ReadOnly, access(30, READ_EXTERNAL_STORAGE))
        assertEquals(MediaAccess.ReadOnly, access(33, READ_MEDIA_IMAGES, READ_MEDIA_VIDEO))
    }

    @Test
    fun `access can be partial`() {
        assertEquals(MediaAccess.Partial, access(33, READ_MEDIA_IMAGES))
        assertEquals(MediaAccess.Partial, access(34, READ_MEDIA_VISUAL_USER_SELECTED))
        assertEquals(
            MediaAccess.ReadOnly,
            access(34, READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED),
        )
    }

    @Test
    fun `asks only for permissions that exist`() {
        assertEquals(listOf(READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE), runtimePermissions(26).toList())
        assertEquals(listOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION), runtimePermissions(30).toList())
        assertEquals(
            listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION),
            runtimePermissions(33).toList(),
        )
        assertEquals(
            listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION),
            runtimePermissions(34).toList(),
        )
    }
}
