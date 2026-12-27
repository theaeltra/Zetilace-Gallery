package com.zetilace.gallery.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The same bytes are checked by the tests in `ops/wire.rs`. */
class FileJobTest {
    @Test
    fun `job layout matches Rust`() {
        val job = FileJob(FileAction.Move, listOf(FileItem("/a/é", "/b/c", ConflictChoice.Replace)))
        assertEquals(
            "0101010000000205002f612fc3a904002f622f63",
            FileJobFormat.write(job, atomicRename = true).toHexString(),
        )
    }

    @Test
    fun `outcomes are read`() {
        val bytes = "04000000000003002fc3a90000010000000000020302002f6201006d0307000001006d".hexToByteArray()
        assertEquals(
            listOf(
                FileOutcome.Done("/é"),
                FileOutcome.Skipped,
                FileOutcome.CopiedOnly("/b", FailureReason.SourceChanged),
                FileOutcome.Failed(FailureReason.NoSpace, "m"),
            ),
            FileJobFormat.readOutcomes(bytes),
        )
    }

    @Test
    fun `unknown reasons are kept as other`() {
        assertEquals(FailureReason.Damaged, FailureReason.of(13))
        assertEquals(FailureReason.Other, FailureReason.of(99))
    }
}
