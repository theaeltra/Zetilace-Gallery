package com.zetilace.gallery.ui.library

import com.zetilace.gallery.data.LibraryState
import com.zetilace.gallery.data.MediaAccess
import com.zetilace.gallery.data.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryUiStateTest {
    private val grid = testGrid(listOf("a"), listOf(0 to 1L, 0 to 2L, 0 to 3L))

    private fun state(
        count: Int,
        sync: SyncStatus,
        access: MediaAccess = MediaAccess.Full,
        grid: LibraryGrid? = this.grid,
    ) = libraryUiState(access, LibraryState.Ready(1, count, sync), grid)

    @Test
    fun `cached media shows before the sync ends or if it fails`() {
        for (sync in SyncStatus.entries) {
            assertEquals(LibraryUiState.Content(grid, MediaAccess.Full), state(3, sync))
        }
    }

    @Test
    fun `media is loading until its grid is ready`() {
        assertEquals(LibraryUiState.Loading, state(3, SyncStatus.Done, grid = null))
    }

    @Test
    fun `an empty library is only reported after a sync`() {
        assertEquals(LibraryUiState.Loading, state(0, SyncStatus.Running, grid = null))
        assertEquals(LibraryUiState.Empty(MediaAccess.Full), state(0, SyncStatus.Done, grid = null))
        assertEquals(LibraryUiState.Failed, state(0, SyncStatus.Failed, grid = null))
    }

    @Test
    fun `missing access hides cached media`() {
        assertEquals(LibraryUiState.NeedsAccess, state(3, SyncStatus.Done, MediaAccess.None))
        assertEquals(LibraryUiState.NeedsAccess, libraryUiState(MediaAccess.None, LibraryState.Loading, null))
        assertEquals(LibraryUiState.Unsupported, libraryUiState(MediaAccess.None, LibraryState.Unsupported, null))
    }
}
