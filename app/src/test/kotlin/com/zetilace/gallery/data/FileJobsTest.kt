package com.zetilace.gallery.data

import com.zetilace.gallery.core.ConflictChoice
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.FileItem
import com.zetilace.gallery.core.FileJob
import com.zetilace.gallery.core.FileOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileJobsTest {
    private val roots = listOf("/storage/emulated/0", "/storage/1234-5678")
    private val a = FileItem("/storage/emulated/0/DCIM/a.jpg", "/storage/emulated/0/Pictures/a.jpg")
    private val b = FileItem("/storage/emulated/0/DCIM/b.jpg", "/storage/emulated/0/Pictures/b.jpg")

    @Test
    fun `undo moves only what was moved, from where it ended up`() {
        val outcomes = listOf(
            FileOutcome.Done("/storage/emulated/0/Pictures/a (1).jpg"),
            FileOutcome.Failed(FailureReason.Busy, ""),
        )
        val expected = FileItem("/storage/emulated/0/Pictures/a (1).jpg", a.source)
        assertEquals(
            FileJob(FileAction.Move, listOf(expected)),
            undoOf(FileJob(FileAction.Move, listOf(a, b)), outcomes, roots),
        )
    }

    @Test
    fun `copies, replaced files and other volumes cannot be undone`() {
        val done = listOf(FileOutcome.Done(a.target))
        assertNull(undoOf(FileJob(FileAction.Copy, listOf(a)), done, roots))
        val replacing = a.copy(conflict = ConflictChoice.Replace)
        assertNull(undoOf(FileJob(FileAction.Move, listOf(replacing)), done, roots))
        val away = a.copy(target = "/storage/1234-5678/a.jpg")
        assertNull(undoOf(FileJob(FileAction.Move, listOf(away)), listOf(FileOutcome.Done(away.target)), roots))
        assertNull(undoOf(FileJob(FileAction.Move, listOf(a)), listOf(FileOutcome.Skipped), roots))
    }

    @Test
    fun `MediaStore hears about new and missing files only`() {
        val outcomes = listOf(FileOutcome.Done(a.target), FileOutcome.Skipped)
        assertEquals(listOf(a.target), changedPaths(FileJob(FileAction.Copy, listOf(a, b)), outcomes))
        assertEquals(listOf(a.target, a.source), changedPaths(FileJob(FileAction.Move, listOf(a, b)), outcomes))
        val failed = listOf(
            FileOutcome.CopiedOnly(a.target, FailureReason.NotWritable),
            FileOutcome.Failed(FailureReason.SourceMissing, ""),
        )
        assertEquals(listOf(a.target, b.source), changedPaths(FileJob(FileAction.Move, listOf(a, b)), failed))
    }
}
