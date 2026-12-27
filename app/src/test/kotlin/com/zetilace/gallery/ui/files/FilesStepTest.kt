package com.zetilace.gallery.ui.files

import com.zetilace.gallery.core.ConflictChoice
import com.zetilace.gallery.core.FailureReason
import com.zetilace.gallery.core.FileAction
import com.zetilace.gallery.core.FileItem
import com.zetilace.gallery.core.FileJob
import com.zetilace.gallery.core.FolderRef
import com.zetilace.gallery.data.AlbumEntry
import com.zetilace.gallery.data.JobKind
import com.zetilace.gallery.data.JobSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesStepTest {
    private val target = AlbumEntry(FolderRef("main", "Pictures/New"), "New", "/s/Pictures/New", 0, null)

    @Test
    fun `files that are in the folder already are left out`() {
        assertEquals(
            listOf(FileItem("/s/DCIM/a.jpg", "/s/Pictures/New/a.jpg")),
            itemsFor(listOf("/s/DCIM/a.jpg", "/s/Pictures/New/b.jpg"), target.path),
        )
    }

    @Test
    fun `conflicts are settled one by one or all at once`() {
        val items = itemsFor(listOf("/s/a", "/s/b", "/s/c", "/s/d"), target.path)
        val first = FilesStep.Conflicts(FileJob(FileAction.Copy, items), target, listOf(0, 2, 3))
        assertEquals("a", first.name)

        val second = first.resolved(ConflictChoice.Skip, forAll = false)
        assertEquals("c", second.name)
        assertEquals(2, second.left)

        val settled = second.resolved(ConflictChoice.Replace, forAll = true)
        assertEquals(0, settled.left)
        assertEquals(
            listOf(ConflictChoice.Skip, ConflictChoice.KeepBoth, ConflictChoice.Replace, ConflictChoice.Replace),
            settled.job.items.map { it.conflict },
        )
    }

    @Test
    fun `cancelling is not a problem`() {
        fun summary(copiedOnly: Int, vararg failures: FailureReason) =
            JobSummary(1, JobKind.Move, "New", 1, 0, copiedOnly, failures.associateWith { 1 }, null)
        assertFalse(summary(0).hasProblems)
        assertFalse(summary(0, FailureReason.Cancelled).hasProblems)
        assertTrue(summary(0, FailureReason.Cancelled, FailureReason.NoSpace).hasProblems)
        assertTrue(summary(1).hasProblems)
    }
}
