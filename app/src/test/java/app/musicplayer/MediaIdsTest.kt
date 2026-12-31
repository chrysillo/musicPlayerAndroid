package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaIdsTest {
    private val uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FA"

    @Test fun roundTrips() {
        assertEquals(uri, MediaIds.uriOf(MediaIds.folder(uri)))
        assertEquals(uri, MediaIds.uriOf(MediaIds.track(uri)))
        assertTrue(MediaIds.isFolder(MediaIds.folder(uri)))
        assertTrue(MediaIds.isTrack(MediaIds.track(uri)))
    }

    @Test fun rejectsMalformed() {
        assertNull(MediaIds.uriOf(MediaIds.ROOT))
        assertNull(MediaIds.uriOf("d:"))
        assertNull(MediaIds.uriOf("x:" + uri))
        assertNull(MediaIds.uriOf("t:" + "a".repeat(MediaIds.MAX_LENGTH)))
        assertTrue(MediaIds.isValid(MediaIds.ROOT))
        assertFalse(MediaIds.isValid(""))
    }

    @Test fun titleDropsExtension() {
        assertEquals("01 Song", MediaIds.title("01 Song.flac"))
        assertEquals("No extension", MediaIds.title("No extension"))
        assertEquals(".hidden", MediaIds.title(".hidden"))
    }

    @Test fun sortsFoldersFirstThenNaturally() {
        data class E(val name: String, val dir: Boolean)
        val sorted = MediaIds.sorted(
            listOf(E("10 Ten.mp3", false), E("b", true), E("2 Two.mp3", false), E("A", true), E("02 Two.mp3", false)),
            { it.dir }, { it.name }
        ).map { it.name }
        assertEquals(listOf("A", "b", "2 Two.mp3", "02 Two.mp3", "10 Ten.mp3"), sorted)
    }

    @Test fun playAllRoundTrips() {
        val folder = MediaIds.folder(uri)
        assertEquals(folder, MediaIds.playAllTarget(MediaIds.playAll(folder)))
        assertFalse(MediaIds.isValid(MediaIds.playAll(folder)))
    }

    @Test fun playAllRejectsNonFolders() {
        assertNull(MediaIds.playAllTarget(MediaIds.playAll(MediaIds.track(uri))))
        assertNull(MediaIds.playAllTarget(MediaIds.playAll(MediaIds.ROOT)))
        assertNull(MediaIds.playAllTarget(MediaIds.folder(uri)))
    }

    @Test fun playlistIds() {
        assertEquals("Road trip", MediaIds.playlistOf(MediaIds.playlist("Road trip")))
        assertEquals(MediaIds.playlist("Gym"), MediaIds.playAllTarget(MediaIds.playAll(MediaIds.playlist("Gym"))))
        org.junit.Assert.assertNull(MediaIds.playlistOf("l:../x"))
        assertNull(MediaIds.playAllTarget(MediaIds.playAll("l:../x")))
    }

    @Test fun albumsAndAllSongsPlayAndShuffle() {
        val album = MediaIds.album(-42)
        assertEquals(-42L, MediaIds.albumOf(album))
        assertNull(MediaIds.albumOf("a:x"))
        assertEquals(album, MediaIds.playAllTarget(MediaIds.playAll(album)))
        assertEquals(album, MediaIds.shuffleAllTarget(MediaIds.shuffleAll(album)))
        assertEquals(MediaIds.ALL_SONGS, MediaIds.shuffleAllTarget(MediaIds.shuffleAll(MediaIds.ALL_SONGS)))
        assertNull(MediaIds.shuffleAllTarget(MediaIds.playAll(album)))
        assertNull(MediaIds.shuffleAllTarget(MediaIds.shuffleAll(MediaIds.track(uri))))
    }

    @Test fun groupIds() {
        assertEquals("S0", MediaIds.groupOf(MediaIds.group(MediaIds.ALBUMS, "S0"), MediaIds.ALBUMS))
        assertNull(MediaIds.groupOf(MediaIds.group(MediaIds.ALBUMS, "S0"), MediaIds.ALL_SONGS))
    }
}
