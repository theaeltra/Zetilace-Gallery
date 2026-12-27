package com.zetilace.gallery.data

import com.zetilace.gallery.core.FolderRef
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderStoreTest {
    private fun folders(vararg paths: String) = paths.map { FolderRef("main", it) }

    @Test
    fun `renaming moves the folders inside`() {
        assertEquals(
            folders("New", "New/In", "Older") + FolderRef("card", "Old"),
            renamed(
                folders("Old", "Old/In", "Older") + FolderRef("card", "Old"),
                FolderRef("main", "Old"),
                FolderRef("main", "New"),
            ),
        )
    }

    @Test
    fun `a folder is listed once after taking the name of another one`() {
        assertEquals(
            folders("New"),
            renamed(folders("Old", "New"), FolderRef("main", "Old"), FolderRef("main", "New")),
        )
    }
}
