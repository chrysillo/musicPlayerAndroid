package app.musicplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatsTest {
    @Test fun audioByExtension() {
        assertTrue(Formats.isAudio("Song.MP3", null))
        assertTrue(Formats.isAudio("Song.flac", "application/octet-stream"))
        assertTrue(Formats.isAudio("Song.m4a", null))
    }

    @Test fun leavesOutOthers() {
        assertFalse(Formats.isAudio("list.m3u", "audio/x-mpegurl"))
        assertFalse(Formats.isAudio("cover.jpg", "image/jpeg"))
        assertFalse(Formats.isAudio(".Song.mp3", "audio/mpeg"))
        assertFalse(Formats.isAudio("Song.wav", "audio/wav"))
    }

    @Test fun noExtensionUsesMime() {
        assertTrue(Formats.isAudio("Song", "audio/mp4"))
        assertFalse(Formats.isAudio("Song", null))
    }
}
