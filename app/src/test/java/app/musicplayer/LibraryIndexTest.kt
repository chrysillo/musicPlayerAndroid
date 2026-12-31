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

    @Test fun genresMergeSpellingsAndKeepToTheChosenFolders() {
        fun song(id: Long, dir: String, artist: String, genre: String) =
            LibraryIndex.Track(id, "/storage/emulated/0/$dir/$id.mp3", "s$id", artist, "", 0, genre)
        val index = LibraryIndex(
            listOf(
                song(1, "M", "B", "Pop / Rock"), song(2, "M", "A", "Pop/Rock"), song(3, "M", "C", "Pop/Rock"),
                song(4, "M", "A", "Jazz, Blues"), song(5, "M", "A", "Jazz, Jazz"), song(6, "M", "A", ""), song(7, "Other", "A", "Folk")
            ), emptyList()
        )
        val genres = index.genres(listOf("/storage/emulated/0/M"))
        assertEquals(listOf("Blues", "Jazz", "Pop/Rock"), genres.map { it.name })
        assertEquals(listOf(listOf(4L), listOf(4L, 5L), listOf(2L, 1L, 3L)), genres.map { g -> g.tracks.map { it.id } })
    }
}
