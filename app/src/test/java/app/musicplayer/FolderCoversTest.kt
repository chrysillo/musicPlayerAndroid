package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderCoversTest {
    private fun t(id: Long, album: String) = LibraryIndex.Track(id, "/m/$id.mp3", "s$id", "a", album, 0)

    @Test fun oneSongPerAlbumInOrder() {
        val picked = FolderCovers.albums(listOf(t(1, "One"), t(2, "One"), t(3, "Two"), t(4, " two ")))
        assertEquals(listOf(listOf(1L, 2L), listOf(3L, 4L)), picked.map { a -> a.map { it.id } })
    }

    @Test fun atMostMax() {
        val many = (1..150L).map { t(it, "Album $it") }
        assertEquals(FolderCovers.MAX, FolderCovers.albums(many).size)
    }
}
