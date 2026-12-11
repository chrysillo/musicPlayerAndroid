package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uTest {
    private val a = M3u.Entry("/storage/emulated/0/Music/A/01 One.mp3", "One", "Artist", 215_000)
    private val b = M3u.Entry("/storage/emulated/0/Music/B/Two.flac")

    @Test fun roundTrips() {
        val p = M3u.Playlist("Road trip", listOf(a, b))
        val text = M3u.encode(p)
        assertEquals(
            "#EXTM3U\n#PLAYLIST:Road trip\n#EXTINF:215,Artist - One\n${a.path}\n#EXTINF:-1,\n${b.path}\n", text
        )
        assertEquals(listOf(a.path, b.path), M3u.decode(text, "x").entries.map { it.path })
        assertEquals("Road trip", M3u.decode(text, "x").name)
    }

    @Test fun readsPlainM3u() {
        val p = M3u.decode("\uFEFF# comment\r\n/music/a.mp3\r\nrelative/b.mp3\r\n\r\n", "Gym")
        assertEquals("Gym", p.name)
        assertEquals(listOf("/music/a.mp3"), p.entries.map { it.path })
    }

    @Test fun fileStems() {
        assertEquals("AC_DC _ best", M3u.fileStem("AC/DC : best"))
        assertEquals("Playlist", M3u.fileStem(" .. "))
        assertEquals("Chill", M3u.fileStem("Chill"))
    }
}
