package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderAccessTest {
    @Test fun mapsDocumentIdsToPaths() {
        assertEquals("/storage/emulated/0/Music", FolderAccess.pathOf("primary:Music"))
        assertEquals("/storage/emulated/0", FolderAccess.pathOf("primary:"))
        assertEquals("/storage/1234-ABCD/Music/A", FolderAccess.pathOf("1234-ABCD:Music/A"))
        assertNull(FolderAccess.pathOf("nocolon"))
    }

    @Test fun mapsPathsToDocumentIds() {
        assertEquals("primary:Music/Album", FolderAccess.docIdOf("/storage/emulated/0/Music/Album"))
        assertEquals("1234-ABCD:Music", FolderAccess.docIdOf("/storage/1234-ABCD/Music"))
        assertNull(FolderAccess.docIdOf("/data/x"))
        assertNull(FolderAccess.docIdOf("/storage/emulated/10/x"))
    }

    @Test fun movesPathsUnderTheRenamedFolder() {
        assertEquals("/m/New", FolderAccess.moved("/m/Old", "/m/Old", "/m/New"))
        assertEquals("/m/New/a.mp3", FolderAccess.moved("/m/Old/a.mp3", "/m/Old", "/m/New"))
        assertEquals("/m/Older/a.mp3", FolderAccess.moved("/m/Older/a.mp3", "/m/Old", "/m/New"))
    }

    @Test fun rejectsBadNames() {
        assertTrue(FolderAccess.validName("Abbey Road (1969)"))
        assertFalse(FolderAccess.validName("a/b"))
        assertFalse(FolderAccess.validName(".."))
        assertFalse(FolderAccess.validName("  "))
    }
}
