package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryIndexTest {
    private val sd = "/storage/9016-4EF8"
    private val phone = "/storage/emulated/0"
    private fun t(id: Long, path: String, title: String = "", artist: String = "") =
        LibraryIndex.Track(id, path, title, artist, "", 0)

    private val index = LibraryIndex(
        listOf(
            t(1, "$sd/music/METAL/Deftones/adrenaline/10 - Fireal.mp3", "Fireal", "Deftones"),
            t(2, "$sd/music/METAL/Deftones/adrenaline/2 - Minus.mp3", "Minus Blindfold", "Deftones"),
            t(3, "$sd/music/DISCO/Song.flac", "Song", "Chic"),
            t(4, "$sd/rain.mp3", "Rain"),
            t(5, "$phone/Music/Mili.m4a", "Sleep Talk", "Mili"),
            t(6, "$phone/Music/list.m3u"),
            t(7, "$phone/Ringtones/beep.ogg")
        ),
        listOf(LibraryIndex.Volume(phone, "Phone"), LibraryIndex.Volume(sd, "Lexar SD card"))
    )

    @Test fun volumesWithMusicPhoneFirst() {
        assertEquals(listOf("Phone", "Lexar SD card"), index.volumes().map { it.name })
    }

    @Test fun foldersAndTracks() {
        assertEquals(listOf("$sd/music"), index.subfolders(sd))
        assertEquals(listOf("$sd/music/DISCO", "$sd/music/METAL"), index.subfolders("$sd/music"))
        assertEquals(listOf(2L, 1L), index.tracks("$sd/music/METAL/Deftones/adrenaline").map { it.id })
        assertEquals(listOf(4L), index.tracks(sd).map { it.id })
        assertEquals(3, index.countBelow("$sd/music"))
        assertEquals("Lexar SD card", index.nameOf(sd))
        assertEquals("METAL", index.nameOf("$sd/music/METAL"))
    }

    @Test fun tracksBelowInBrowsingOrder() {
        assertEquals(listOf(3L, 2L, 1L), index.tracksBelow("$sd/music", 10).map { it.id })
        assertEquals(listOf(4L, 3L), index.tracksBelow(sd, 2).map { it.id })
    }

    @Test fun leavesOutOtherFiles() {
        assertNull(index.track(6))
        assertNull(index.track(7))
        assertFalse(index.hasMusic("$phone/Ringtones"))
        assertTrue(index.hasMusic("$phone/Music"))
    }

    @Test fun searchesWithinFolders() {
        assertEquals(listOf(2L, 1L), index.search("deftones", emptyList(), 10).map { it.id })
        assertEquals(listOf(3L), index.search("song chic", emptyList(), 10).map { it.id })
        assertEquals(emptyList<Long>(), index.search("mili", listOf("$sd/music"), 10).map { it.id })
    }

    @Test fun guessesVolumes() {
        assertEquals(phone, LibraryIndex.guessVolume("$phone/Music/a.mp3"))
        assertEquals(sd, LibraryIndex.guessVolume("$sd/a.mp3"))
        assertNull(LibraryIndex.guessVolume("/sdcard/a.mp3"))
    }

    @Test fun volumesGuessedWhenUnknown() {
        val i = LibraryIndex(listOf(t(1, "$sd/a/b.mp3")), emptyList())
        assertEquals(listOf("SD card"), i.volumes().map { it.name })
    }

    @Test fun searchFoldersByName() {
        assertEquals(listOf("$sd/music/METAL/Deftones"), index.searchFolders("deft", emptyList(), 10))
        assertEquals(listOf("$sd/music/METAL/Deftones/adrenaline"), index.searchFolders("ADREN", listOf("$sd/music"), 10))
        assertEquals(emptyList<String>(), index.searchFolders("deftones", listOf("$phone/Music"), 10))
        assertEquals(emptyList<String>(), index.searchFolders("  ", emptyList(), 10))
    }

    @Test fun albumsKeepToTheChosenFoldersAndTrackOrder() {
        fun song(id: Long, path: String, artist: String, album: String, albumId: Long, n: Int) =
            LibraryIndex.Track(id, path, "s$id", artist, album, 0, albumId, n)
        val index = LibraryIndex(
            listOf(
                song(1, "/storage/emulated/0/M/a.mp3", "X", "One", 7, 2), song(2, "/storage/emulated/0/M/b.mp3", "X", "One", 7, 1),
                song(3, "/storage/emulated/0/M/c.mp3", "X", "Mix", 8, 1), song(4, "/storage/emulated/0/M/d.mp3", "Y", "Mix", 8, 2),
                song(5, "/storage/emulated/0/M/e.mp3", "X", "", 9, 0), song(6, "/storage/emulated/0/Other/f.mp3", "X", "Far", 10, 0)
            ), emptyList()
        )
        val albums = index.albums(listOf("/storage/emulated/0/M")).associateBy { it.id }
        assertEquals(setOf(7L, 8L), albums.keys)
        assertEquals(listOf(2L, 1L), albums[7L]!!.tracks.map { it.id })
        assertEquals("X", albums[7L]!!.artist)
        assertEquals("", albums[8L]!!.artist)
    }
}
