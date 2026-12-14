package app.musicplayer

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Finds the tags of a song (or, for a folder, of its album) online, only when asked: the iTunes
 * search and MusicBrainz. Each match carries title, artist, album, album artist, track, year,
 * genre and a cover [OnlineArt.download] can fetch. Only the names searched for are sent.
 * Network calls; never on the main thread.
 */
class OnlineTags(private val art: OnlineArt) {
    /** One match; [cover] is an id for [OnlineArt.download], "" when there's none. */
    data class Match(
        val title: String, val artist: String, val album: String, val albumArtist: String,
        val track: String, val year: String, val genre: String, val source: String,
        val thumb: String, val cover: String
    ) {
        fun json(): JSONObject = JSONObject().put("title", title).put("artist", artist).put("album", album)
            .put("albumartist", albumArtist).put("track", track).put("year", year).put("genre", genre)
            .put("source", source).put("thumb", thumb).put("cover", cover)
    }

    class Result(val matches: List<Match>, val failed: List<String>)

    /**
     * Matches for a song by [artist] and [title] (and [album], which ranks its own first), or with
     * [album] true for an album by [artist] named [name]. Each source on its own: one failing still
     * leaves the other's matches. Throws when neither answers.
     */
    fun search(artist: String, title: String, album: String, isAlbum: Boolean): Result {
        val failed = ArrayList<String>()
        val apple = try { parseItunes(String(art.get(itunesUrl(artist, title, album, isAlbum)), Charsets.UTF_8), isAlbum) }
            catch (e: Exception) { failed += "iTunes"; emptyList() }
        val brainz = try { musicBrainz(artist, title, album, isAlbum) } catch (e: Exception) { failed += "MusicBrainz"; emptyList() }
        if (failed.size == 2) throw IllegalStateException("No source answered")
        return Result(rank(apple + brainz, artist, title, album, isAlbum), failed)
    }

    private fun itunesUrl(artist: String, title: String, album: String, isAlbum: Boolean): String {
        val words = listOf(artist, if (isAlbum) album else title).filter { it.isNotBlank() }.joinToString(" ")
        return "https://itunes.apple.com/search?media=music&limit=25&entity=" + (if (isAlbum) "album" else "song") +
            "&term=" + URLEncoder.encode(words, "UTF-8")
    }

    private fun musicBrainz(artist: String, title: String, album: String, isAlbum: Boolean): List<Match> {
        val out = ArrayList<Match>()
        CoverQuery.attempts(artist, if (isAlbum) album else "", if (isAlbum) "" else title)
            .filter { it.first == (if (isAlbum) "release-group" else "recording") }
            .take(2).forEachIndexed { i, (entity, query) ->
                if (out.isNotEmpty()) return out
                if (i > 0) Thread.sleep(1100)  // MusicBrainz allows about one request a second
                val url = "https://musicbrainz.org/ws/2/$entity/?fmt=json&limit=15&query=" + URLEncoder.encode(query, "UTF-8")
                out += parseMusicBrainz(String(art.getPolitely(url), Charsets.UTF_8), isAlbum)
            }
        return out
    }

    companion object {
        private const val MAX = 30
        // Folders a song's artist folder can't be.
        private val ROOTS = setOf("storage", "emulated", "sdcard", "music", "download", "downloads", "media", "audio")

        /** Matches from an iTunes search answer. */
        fun parseItunes(body: String, isAlbum: Boolean): List<Match> {
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            return (0 until results.length()).mapNotNull { i ->
                val r = results.optJSONObject(i) ?: return@mapNotNull null
                val artwork = r.optString("artworkUrl100")
                val artist = r.optString("artistName")
                Match(
                    title = if (isAlbum) "" else r.optString("trackName"), artist = artist,
                    album = r.optString("collectionName"),
                    albumArtist = r.optString("collectionArtistName").ifEmpty { if (isAlbum) artist else "" },
                    track = if (isAlbum) "" else r.optInt("trackNumber", 0).takeIf { it > 0 }?.toString().orEmpty(),
                    year = r.optString("releaseDate").take(4), genre = r.optString("primaryGenreName"),
                    source = "iTunes", thumb = OnlineArt.itunesArt(artwork, 250).orEmpty(),
                    cover = if (OnlineArt.itunesArt(artwork, 250) != null) "it:$artwork" else ""
                )
            }
        }

        /** Matches from a MusicBrainz recording or release-group search answer: a recording gives one per album it's on (up to 3). */
        fun parseMusicBrainz(body: String, isAlbum: Boolean): List<Match> {
            val json = JSONObject(body)
            fun credit(o: JSONObject?): String {
                val a = o?.optJSONArray("artist-credit") ?: return ""
                return (0 until a.length()).joinToString("") { a.optJSONObject(it)?.let { c -> c.optString("name") + c.optString("joinphrase") }.orEmpty() }
            }
            fun genre(o: JSONObject?): String {
                val tags = o?.optJSONArray("tags") ?: return ""
                return (0 until tags.length()).mapNotNull { tags.optJSONObject(it) }
                    .filter { it.optInt("count") > 0 }.maxByOrNull { it.optInt("count") }
                    ?.optString("name").orEmpty().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            }
            val out = ArrayList<Match>()
            if (isAlbum) {
                val groups = json.optJSONArray("release-groups") ?: return out
                for (i in 0 until groups.length()) {
                    val g = groups.optJSONObject(i) ?: continue
                    val id = g.optString("id")
                    out += Match("", credit(g), g.optString("title"), credit(g), "", g.optString("first-release-date").take(4),
                        genre(g), "MusicBrainz", if (id.isEmpty()) "" else OnlineArt.thumb(id), id)
                }
                return out
            }
            val recs = json.optJSONArray("recordings") ?: return out
            for (i in 0 until recs.length()) {
                val rec = recs.optJSONObject(i) ?: continue
                val releases = rec.optJSONArray("releases") ?: JSONArray()
                if (releases.length() == 0) {
                    out += Match(rec.optString("title"), credit(rec), "", "", "", rec.optString("first-release-date").take(4),
                        genre(rec), "MusicBrainz", "", "")
                }
                for (j in 0 until minOf(3, releases.length())) {
                    val rel = releases.optJSONObject(j) ?: continue
                    val id = rel.optJSONObject("release-group")?.optString("id").orEmpty()
                    val track = rel.optJSONArray("media")?.optJSONObject(0)?.optJSONArray("track")?.optJSONObject(0)?.optString("number").orEmpty()
                    out += Match(rec.optString("title"), credit(rec), rel.optString("title"), credit(rel).ifEmpty { credit(rec) },
                        track.takeIf { t -> t.all { it.isDigit() } }.orEmpty(), rel.optString("date").take(4),
                        genre(rec), "MusicBrainz", if (id.isEmpty()) "" else OnlineArt.thumb(id), id)
                }
            }
            return out
        }

        private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

        /**
         * Exact title first, then exact artist, then the same album; the rest in the order the
         * sources gave them. The same match from one source shows once.
         */
        fun rank(all: List<Match>, artist: String, title: String, album: String, isAlbum: Boolean): List<Match> {
            val t = key(title); val a = key(artist); val al = key(CoverQuery.clean(album))
            val seen = HashSet<String>()
            return all.filter { seen.add(listOf(it.source, key(it.title), key(it.artist), key(it.album), it.year, it.track).joinToString("|")) }
                .sortedWith(compareBy<Match>(
                    { if (isAlbum) key(CoverQuery.clean(it.album)) != al else key(it.title) != t },
                    { key(it.artist) != a },
                    { !isAlbum && al.isNotEmpty() && key(CoverQuery.clean(it.album)) != al },
                    { it.year.isEmpty() }
                )).take(MAX)
        }

        /**
         * What to search for when a song's tags don't say: the artist from its tag or the folder
         * above the album folder, the title from its tag or the file name ("03 - Song.mp3"), less
         * an "Artist - " in front. [path] is the song's full path.
         */
        fun guess(path: String, artist: String, title: String): Pair<String, String> {
            val parts = path.split('/').filter { it.isNotEmpty() }
            val stem = parts.lastOrNull().orEmpty().substringBeforeLast('.')
                .replace(Regex("^\\d{1,3}\\s*[-._ ]\\s*"), "").replace('_', ' ').trim()
            val folder = if (parts.size >= 3) parts[parts.size - 3] else ""
            val a = artist.trim().ifEmpty { folder.takeUnless { f -> f.lowercase() in ROOTS || f.all { it.isDigit() } }.orEmpty() }
            var t = title.trim().takeUnless { it.isEmpty() || Regex("(?i)^track\\s*\\d+$").matches(it) } ?: stem
            if (a.isNotEmpty() && t.lowercase().startsWith(a.lowercase() + " - ")) t = t.substring(a.length + 3)
            return a to t
        }
    }
}
