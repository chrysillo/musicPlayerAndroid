package app.musicplayer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Finds album covers online, only when asked and only on Wi-Fi: Apple's iTunes search, and
 * MusicBrainz for the albums with the Cover Art Archive for their pictures. Nothing about the user is sent, only the artist, album or
 * title being searched for. Network calls; never on the main thread.
 */
class OnlineArt(private val ctx: Context) {
    companion object {
        private const val AGENT = "MusicPlayer/0.1 (Android)"
        private const val MAX_BYTES = 15 * 1024 * 1024
        private const val RESULTS = 16
        // Fewer albums than this, and a looser search is tried too.
        private const val ENOUGH = 6

        private const val ITUNES = "it:"

        /** An iTunes artwork URL at [size] px; null unless it's Apple's artwork host over https. */
        fun itunesArt(url: String, size: Int): String? {
            val u = try { URL(url) } catch (e: Exception) { return null }
            if (u.protocol != "https" || !u.host.endsWith(".mzstatic.com")) return null
            return url.replace(Regex("/\\d+x\\d+(bb)?\\.(jpg|png|webp)$"), "/${size}x${size}bb.jpg")
        }

        fun thumb(groupId: String) = "https://coverartarchive.org/release-group/$groupId/front-250"
        private fun large(groupId: String, size: Int) = "https://coverartarchive.org/release-group/$groupId/front-$size"
    }

    /** On Wi-Fi (or another network that isn't metered). */
    fun onWifi(): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

    /**
     * Albums that may have a cover: [{ id, title, artist, year, thumb }]. Searches strictly first,
     * then more loosely while too few albums are found.
     */
    fun search(artist: String, album: String, title: String): JSONArray {
        // Each source on its own: one failing still leaves the other's albums.
        val apple = try { itunes(artist, album, title) } catch (e: Exception) { null }
        val brainz = try { musicBrainz(artist, album, title) } catch (e: Exception) { null }
        if (apple == null && brainz == null) throw IllegalStateException("No source answered")
        val out = JSONArray()
        listOfNotNull(apple, brainz).forEach { a -> for (i in 0 until a.length()) out.put(a.get(i)) }
        return out
    }

    /** iTunes albums, which always come with a cover. */
    private fun itunes(artist: String, album: String, title: String): JSONArray {
        val words = listOf(artist, album.ifEmpty { title }).filter { it.isNotBlank() }.joinToString(" ")
        val out = JSONArray()
        if (words.isBlank()) return out
        val entity = if (album.isEmpty() && title.isNotEmpty()) "song" else "album"
        val url = "https://itunes.apple.com/search?media=music&limit=25&entity=$entity&term=" + URLEncoder.encode(words, "UTF-8")
        val results = JSONObject(String(get(url), Charsets.UTF_8)).optJSONArray("results") ?: return out
        val seen = HashSet<Long>()
        for (i in 0 until results.length()) {
            val r = results.optJSONObject(i) ?: continue
            val art = r.optString("artworkUrl100")
            val thumb = itunesArt(art, 250) ?: continue
            if (!seen.add(r.optLong("collectionId")) || out.length() >= RESULTS) continue
            out.put(
                JSONObject().put("id", ITUNES + art).put("title", r.optString("collectionName"))
                    .put("artist", r.optString("artistName")).put("year", r.optString("releaseDate").take(4))
                    .put("type", "").put("source", "iTunes").put("thumb", thumb)
            )
        }
        return out
    }

    private fun musicBrainz(artist: String, album: String, title: String): JSONArray {
        val out = JSONArray()
        val seen = HashSet<String>()
        CoverQuery.attempts(artist, album, title).forEachIndexed { i, (entity, query) ->
            if (out.length() >= ENOUGH) return out
            // MusicBrainz allows about one request a second.
            if (i > 0) Thread.sleep(1100)
            val url = "https://musicbrainz.org/ws/2/$entity/?fmt=json&limit=25&query=" + URLEncoder.encode(query, "UTF-8")
            collect(entity, JSONObject(String(getPolitely(url), Charsets.UTF_8)), out, seen)
        }
        return out
    }

    private fun collect(entity: String, json: JSONObject, out: JSONArray, seen: HashSet<String>) {
        fun add(group: JSONObject?, fallbackArtist: String) {
            val id = group?.optString("id").orEmpty()
            if (id.isEmpty() || out.length() >= RESULTS || !seen.add(id)) return
            out.put(
                JSONObject().put("id", id).put("title", group?.optString("title").orEmpty())
                    .put("artist", fallbackArtist)
                    .put("year", (group?.optString("first-release-date").orEmpty()).take(4))
                    .put("type", group?.optString("primary-type").orEmpty())
                    .put("source", "MusicBrainz").put("thumb", thumb(id))
            )
        }
        fun credit(o: JSONObject): String =
            o.optJSONArray("artist-credit")?.optJSONObject(0)?.optString("name").orEmpty()
        if (entity == "release-group") {
            val groups = json.optJSONArray("release-groups") ?: JSONArray()
            for (i in 0 until groups.length()) groups.optJSONObject(i)?.let { add(it, credit(it)) }
        } else {
            val recs = json.optJSONArray("recordings") ?: JSONArray()
            for (i in 0 until recs.length()) {
                val rec = recs.optJSONObject(i) ?: continue
                val releases = rec.optJSONArray("releases") ?: continue
                for (j in 0 until releases.length()) {
                    val rel = releases.optJSONObject(j) ?: continue
                    val group = rel.optJSONObject("release-group") ?: continue
                    if (!group.has("first-release-date")) group.put("first-release-date", rel.optString("date"))
                    add(group, credit(rec))
                }
            }
        }
    }

    /** The album's front cover, as large as the archive has up to 1200 px. */
    fun download(groupId: String): ByteArray {
        if (groupId.startsWith(ITUNES)) {
            val art = groupId.removePrefix(ITUNES)
            val big = requireNotNull(itunesArt(art, 1200)) { "Bad id" }
            return try { get(big) } catch (e: Exception) { get(requireNotNull(itunesArt(art, 600))) }
        }
        require(Regex("[0-9a-f-]{36}").matches(groupId)) { "Bad id" }
        return try { get(large(groupId, 1200)) } catch (e: Exception) { get(large(groupId, 500)) }
    }

    /** MusicBrainz answers 503 when asked too often; it's asked again, a little later, a few times. */
    private fun getPolitely(url: String): ByteArray {
        var wait = 1200L
        repeat(3) {
            try { return get(url) } catch (e: Busy) { Thread.sleep(wait); wait *= 2 }
        }
        return get(url)
    }

    private class Busy : Exception()

    private fun get(url: String): ByteArray {
        var target = URL(url)
        repeat(5) {
            val c = target.openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", AGENT)
            c.setRequestProperty("Accept", "application/json, image/*")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    val next = URL(target, c.getHeaderField("Location") ?: throw IllegalStateException("Redirect"))
                    // HTTPS only, so nothing is fetched in the clear.
                    if (next.protocol != "https") throw IllegalStateException("Not https")
                    target = next
                    return@repeat
                }
                if (code == 503) throw Busy()
                if (code != 200) throw IllegalStateException("HTTP $code")
                c.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) throw IllegalStateException("Too big")
                    }
                    return out.toByteArray()
                }
            } finally {
                c.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }
}
