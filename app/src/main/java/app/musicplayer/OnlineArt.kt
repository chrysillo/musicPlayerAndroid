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
 * Fetches from the cover and tag sites, only when asked and only on Wi-Fi: covers from iTunes and
 * the Cover Art Archive, and the requests [OnlineTags] makes. Network calls; never on the main thread.
 */
class OnlineArt(private val ctx: Context) {
    companion object {
        private const val AGENT = "MusicPlayer/0.1 (Android)"
        private const val MAX_BYTES = 15 * 1024 * 1024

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
    internal fun getPolitely(url: String): ByteArray {
        var wait = 1200L
        repeat(3) {
            try { return get(url) } catch (e: Busy) { Thread.sleep(wait); wait *= 2 }
        }
        return get(url)
    }

    private class Busy : Exception()

    internal fun get(url: String): ByteArray {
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
