package com.zetilace.gallery.ui.library

import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryUiStateTest {
    private fun state(count: Int, sync: SyncStatus, access: MediaAccess = MediaAccess.Full) =
        libraryUiState(access, LibraryState.Ready(1, count, sync))

    @Test
    fun `cached media shows before the sync ends or if it fails`() {
        for (sync in SyncStatus.entries) {
            assertEquals(LibraryUiState.Content(3, MediaAccess.Full), state(3, sync))
        }
    }

    @Test
    fun `an empty library is only reported after a sync`() {
        assertEquals(LibraryUiState.Loading, state(0, SyncStatus.Running))
        assertEquals(LibraryUiState.Empty(MediaAccess.Full), state(0, SyncStatus.Done))
        assertEquals(LibraryUiState.Failed, state(0, SyncStatus.Failed))
    }

    @Test
    fun `missing access hides cached media`() {
        assertEquals(LibraryUiState.NeedsAccess, state(3, SyncStatus.Done, MediaAccess.None))
        assertEquals(LibraryUiState.NeedsAccess, libraryUiState(MediaAccess.None, LibraryState.Loading))
        assertEquals(LibraryUiState.Unsupported, libraryUiState(MediaAccess.None, LibraryState.Unsupported))
    }
}
