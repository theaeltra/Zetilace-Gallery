package com.zetilace.gallery.data

import com.zetilace.gallery.core.FolderRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumRepositoryTest {
    @Test
    fun `folders that others rely on keep their name`() {
        for (path in listOf("", "DCIM", "DCIM/Camera", "Pictures", "Download")) {
            assertFalse(path, canRename(FolderRef("main", path)))
        }
        assertTrue(canRename(FolderRef("main", "Pictures/Holiday")))
        assertTrue(canRename(FolderRef("main", "Holiday")))
    }

    @Test
    fun `folders are stored relative to their volume`() {
        assertEquals(
            FolderRef("main", "Pictures/Holiday"),
            folderAt("main", "/storage/emulated/0", "/storage/emulated/0/Pictures/Holiday"),
        )
    }
}
