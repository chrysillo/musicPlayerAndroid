package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineTagsTest {
    @Test fun guessesFromFileNameWhenTagsAreEmpty() {
        assertEquals("Deftones" to "Be Quiet and Drive", OnlineTags.guess("/storage/emulated/0/Music/Deftones/Around the Fur/04 - Be Quiet and Drive.mp3", "", ""))
    }

    @Test fun placeholderTitleUsesFileNameAndDropsArtistPrefix() {
        assertEquals("Cold" to "Stupid Girl", OnlineTags.guess("/x/y/z/Cold - Stupid Girl.mp3", "Cold", "Track 03"))
    }

    @Test fun neverTakesAStorageFolderForTheArtist() {
        assertEquals("" to "Song", OnlineTags.guess("/storage/emulated/0/Song.mp3", "", ""))
        assertEquals("" to "Song", OnlineTags.guess("/storage/emulated/0/Music/x/Song.mp3", "", ""))
    }

    @Test fun readsItunesSongs() {
        val body = """{"results":[{"trackName":"Change","artistName":"Deftones","collectionName":"White Pony","trackNumber":3,
            "releaseDate":"2000-06-20T07:00:00Z","primaryGenreName":"Alternative","artworkUrl100":"https://is1-ssl.mzstatic.com/a/100x100bb.jpg"}]}"""
        val m = OnlineTags.parseItunes(body, false).single()
        assertEquals("Change", m.title); assertEquals("3", m.track); assertEquals("2000", m.year); assertEquals("Alternative", m.genre)
        assertEquals("it:https://is1-ssl.mzstatic.com/a/100x100bb.jpg", m.cover)
    }

    @Test fun readsMusicBrainzRecordingsWithTheirTopTag() {
        val body = """{"recordings":[{"title":"Change","artist-credit":[{"name":"Deftones"}],
            "tags":[{"count":1,"name":"rock"},{"count":4,"name":"alternative metal"}],
            "releases":[{"title":"White Pony","date":"2000-06-20","release-group":{"id":"g1"},"media":[{"track":[{"number":"3"}]}]}]}]}"""
        val m = OnlineTags.parseMusicBrainz(body, false).single()
        assertEquals("White Pony", m.album); assertEquals("3", m.track); assertEquals("Alternative Metal", m.genre); assertEquals("g1", m.cover)
    }

    @Test fun ranksExactMatchesAndTheSameAlbumFirst() {
        fun m(title: String, artist: String, album: String) = OnlineTags.Match(title, artist, album, "", "", "2000", "", "iTunes", "", "")
        val ranked = OnlineTags.rank(
            listOf(m("Change (Live)", "Deftones", "Live"), m("Change", "Deftones", "B-Sides"), m("Change", "Deftones", "White Pony"), m("Change", "Deftones", "White Pony")),
            "deftones", "change", "White Pony (Deluxe Edition)", false
        )
        assertEquals(listOf("White Pony", "B-Sides", "Live"), ranked.map { it.album })
    }
}
