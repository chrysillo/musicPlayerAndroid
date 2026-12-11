package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun makesAddsRemovesRenamesDeletes() {
        val store = PlaylistStore(tmp.newFolder())
        assertTrue(store.isEmpty())
        val id = store.create("Gym")!!
        assertEquals("Gym 2", store.create("Gym"))
        assertTrue(store.add(id, listOf(M3u.Entry("/m/a.mp3"), M3u.Entry("/m/b.mp3"))))
        assertTrue(store.removeAt(id, 0))
        assertEquals(listOf("/m/b.mp3"), store.read(id)!!.entries.map { it.path })
        assertTrue(store.rename(id, "Gym mix"))
        assertEquals(listOf("Gym", "Gym mix"), store.list().map { it.name })
        assertTrue(store.delete(id))
        assertNull(store.read(id))
    }

    @Test fun refusesPathIds() {
        val store = PlaylistStore(tmp.newFolder())
        assertNull(store.read("../queue"))
        assertFalse(store.delete("a/b"))
        assertNull(store.create("   "))
    }
}
