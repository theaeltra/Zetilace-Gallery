package com.zetilace.gallery.data

import com.zetilace.gallery.core.ConflictChoice
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.FileItem
import com.zetilace.gallery.core.FileJob
import com.zetilace.gallery.core.FileOutcome
import com.zetilace.gallery.core.FileStamp
import com.zetilace.gallery.core.MediaKind
import com.zetilace.gallery.core.TrashedFile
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

    @Test
    fun `files that were replaced or got another name do not make their target a favorite`() {
        val renamed = listOf(FileOutcome.Done("/storage/emulated/0/Pictures/a (1).jpg"), FileOutcome.Done(b.target))
        val expected = listOf(a.target, b.target)
        val move = FileJob(FileAction.Move, listOf(a, b))
        assertEquals(listOf(a.target), wrongFavorites(move, renamed, expected))
        assertEquals(emptyList<String>(), wrongFavorites(move, renamed, emptyList()))
        val replacing = FileJob(FileAction.Copy, listOf(a.copy(conflict = ConflictChoice.Replace), b))
        val done = listOf(FileOutcome.Done(a.target), FileOutcome.Skipped)
        assertEquals(listOf(a.target), wrongFavorites(replacing, done, emptyList()))
    }

    @Test
    fun `files are expected at the first free name`() {
        val skipped = b.copy(conflict = ConflictChoice.Skip)
        val job = FileJob(FileAction.Move, listOf(a, skipped, FileItem("/a/x.y/noext", "/b/x.y/noext")))
        val taken = setOf(a.target, skipped.target, "/b/x.y/noext", "/b/x.y/noext (1)")
        val first = a.target.replace(".jpg", " (1).jpg")
        assertEquals(listOf(first, null, "/b/x.y/noext (2)"), expectedPaths(job) { it in taken })
        assertEquals(job.items.map { it.target }, expectedPaths(job) { false })
    }

    @Test
    fun `files in the trash go back to where they were`() {
        val trashed = "/storage/emulated/0/.zetilace-trash/1-0/a.jpg"
        val work = FileWork(JobKind.Trash, listOf(a.copy(target = ""), b.copy(target = "")))
        val outcomes = listOf(FileOutcome.Done(trashed), FileOutcome.Failed(FailureReason.Busy, ""))
        val restore = FileWork(JobKind.Restore, listOf(FileItem(trashed, a.source)))
        assertEquals(restore, restoreOf(work, outcomes))
        assertEquals(listOf(a.source, trashed), trashPaths(work, outcomes))

        val restored = listOf(FileOutcome.Done("/storage/emulated/0/DCIM/a (1).jpg"))
        assertEquals(listOf("/storage/emulated/0/DCIM/a (1).jpg"), trashPaths(restore, restored))
        assertNull(restoreOf(restore, restored))

        fun target(origin: String?) =
            restoreItem(TrashedFile(trashed, origin, null, 0, 0, MediaKind.Photo)).target
        assertEquals(a.source, target("DCIM"))
        assertEquals("/storage/emulated/0/a.jpg", target(""))
        assertEquals("/storage/emulated/0/Pictures/a.jpg", target(null))
    }

    @Test
    fun `only the file that the user was asked about is replaced`() {
        val stamp = FileStamp(10, 1000)
        val replacing = a.copy(conflict = ConflictChoice.Replace, replaces = stamp)
        val job = FileJob(FileAction.Copy, listOf(replacing, b.copy(conflict = ConflictChoice.Skip)))
        assertEquals(job, keepChanged(job) { stamp })

        val keeping = replacing.copy(conflict = ConflictChoice.KeepBoth)
        assertEquals(keeping, keepChanged(job) { FileStamp(11, 1000) }.items[0])
        assertEquals(keeping, keepChanged(job) { null }.items[0])
        val unknown = FileJob(FileAction.Copy, listOf(replacing.copy(replaces = null)))
        assertEquals(ConflictChoice.KeepBoth, keepChanged(unknown) { null }.items[0].conflict)
    }
}
