package com.zetilace.gallery.root

import com.zetilace.gallery.core.MediaKind
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTextTest {
    private fun shell(command: String): String {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val output = ByteArrayOutputStream()
        process.inputStream.copyTo(output)
        process.waitFor()
        return output.toString("UTF-8")
    }

    @Test
    fun `a shell sees quoted names unchanged`() {
        val names = listOf("a b", "it's", "\$HOME", "`id`", "\$(id)", "-rf", "a\nb", "\\", "\"", "*", "a;b", "''")
        for (name in names) assertEquals(name, shell("printf %s ${quoted(name)}"))
    }

    @Test
    fun `media is found whatever it is called`() {
        val base = File.createTempFile("locked", null).apply { delete() }
        try {
            val folder = File(base, "com.app/it's \$new\nfolder").apply { mkdirs() }
            File(folder, "b 1.JPG").writeText("x")
            File(folder, "-a\n.mp4").writeText("x")
            File(folder, "notes.txt").writeText("x")
            val (found) = lockedFolders(shell(findCommand(base.path)), base.path)
            assertEquals("com.app/it's \$new\nfolder", found.name)
            assertEquals(listOf("-a\n.mp4", "b 1.JPG"), found.files.map { it.name })
            assertEquals(listOf(MediaKind.Video, MediaKind.Photo), found.files.map { it.kind })
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun `only files below the folder are allowed`() {
        val base = "/data/media/0/Android/data"
        assertTrue(isInside("$base/com.app/a.jpg", base))
        assertFalse(isInside(base, base))
        assertFalse(isInside("/data/media/0/Android/data2/a.jpg", base))
        assertFalse(isInside("/data/data/com.app/a.jpg", base))
        assertEquals(emptyList<LockedFolder>(), lockedFolders("/data/data/com.app/a.jpg\u0000", base))
    }

    @Test
    fun `each volume has its own places`() {
        assertEquals(
            listOf("/data/media/10/Android/data", "/storage/emulated/10/Android/data"),
            lockedPlaces("/storage/emulated/10"),
        )
        assertEquals(
            listOf("/mnt/media_rw/1234-5678/Android/data", "/storage/1234-5678/Android/data"),
            lockedPlaces("/storage/1234-5678"),
        )
    }
}
