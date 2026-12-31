package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarRowsTest {
    private val folder = MediaIds.folder("/storage/emulated/0/Music/A")
    private val track = MediaIds.track("content://media/external/audio/media/7")

    @Test fun folderGetsPlayAll() = assertEquals(folder, CarRows.playAllFolder(folder, null, 3))

    @Test fun emptyFolderGetsNone() = assertNull(CarRows.playAllFolder(folder, null, 0))

    @Test fun rootGetsPlayAllOnlyForASingleFolder() {
        assertEquals(folder, CarRows.playAllFolder(MediaIds.ROOT, folder, 5))
        assertNull(CarRows.playAllFolder(MediaIds.ROOT, null, 5))
    }

    @Test fun queueTargetTakesFoldersAndTracks() {
        assertEquals(folder, CarRows.queueTarget(folder))
        assertEquals(track, CarRows.queueTarget(track))
    }

    @Test fun queueTargetRejectsRootPlayAllAndJunk() {
        assertNull(CarRows.queueTarget(MediaIds.ROOT))
        assertNull(CarRows.queueTarget(MediaIds.playAll(folder)))
        assertNull(CarRows.queueTarget("x:whatever"))
        assertNull(CarRows.queueTarget(null))
        assertNull(CarRows.queueTarget("d:" + "a".repeat(MediaIds.MAX_LENGTH)))
    }

    @Test fun foldersAndTracksMakeAGridWithASongsTile() =
        assertEquals(CarRows.Plan(true, folder, MediaIds.songs(folder)), CarRows.plan(folder, null, 2, 5))

    @Test fun foldersOnlyMakeAGridWithoutSongs() =
        assertEquals(CarRows.Plan(true, folder, null), CarRows.plan(folder, null, 3, 0))

    @Test fun tracksOnlyMakeAList() =
        assertEquals(CarRows.Plan(false, folder, null), CarRows.plan(folder, null, 0, 4))

    @Test fun rootOfSeveralFoldersIsAGridWithoutPlayAll() =
        assertEquals(CarRows.Plan(true, null, null), CarRows.plan(MediaIds.ROOT, null, 3, 0))

    @Test fun rootOfOneFolderSplitsItsSongs() =
        assertEquals(CarRows.Plan(true, folder, MediaIds.songs(folder)), CarRows.plan(MediaIds.ROOT, folder, 2, 6))

    @Test fun songsIdRoundTrips() {
        assertEquals(folder, MediaIds.songsFolder(MediaIds.songs(folder)))
        assertNull(MediaIds.songsFolder(MediaIds.songs(track)))
        assertNull(MediaIds.songsFolder(folder))
        assertNull(CarRows.queueTarget(MediaIds.songs(folder)))
    }

    @Test fun foldersShareATabOnlyWhenTheyWouldPushOthersOut() {
        assertEquals(false, CarRows.foldersShareATab(1, 3))
        assertEquals(false, CarRows.foldersShareATab(2, 2))
        assertEquals(true, CarRows.foldersShareATab(2, 3))
    }

    @Test fun sortingIgnoresAccentsCaseAndPunctuation() =
        assertEquals(listOf("10cc", "\"American\"", "Éa", "eb"), CarRows.sorted(listOf("eb", "\"American\"", "10cc", "Éa")) { it })

    @Test fun shortListsAreNotGrouped() = assertNull(CarRows.groups(listOf("a", "b"), 2))

    @Test fun longListsAreGroupedByLetter() {
        val groups = CarRows.groups(listOf("10cc", "abba", "Éa", "sa", "sb", "sl", "sm"), 3)!!
        assertEquals(listOf("#", "A", "E", "Sa – Sl", "Sm"), groups.map { it.label })
        assertEquals(listOf(3, 4, 5), groups[3].items)
        assertEquals(groups.size, groups.map { it.key }.toSet().size)
    }
}
