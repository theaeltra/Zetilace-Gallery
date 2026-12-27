package com.zetilace.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FilesOnDiskTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `finds files at any depth but nothing hidden`() {
        val root = folder.newFolder(".Trip")
        root.resolve("Day 1").mkdir()
        root.resolve(".cache").mkdir()
        listOf("a.jpg", "Day 1/b.jpg", ".zg-1-0.part", ".cache/c.jpg").forEach { root.resolve(it).createNewFile() }

        val expected = setOf(root.resolve("a.jpg").path, root.resolve("Day 1/b.jpg").path)
        assertEquals(expected, filesOnDisk(root.path).toSet())
    }

    @Test
    fun `a missing folder has no files`() {
        assertEquals(emptyList<String>(), filesOnDisk(folder.root.resolve("gone").path))
    }
}
