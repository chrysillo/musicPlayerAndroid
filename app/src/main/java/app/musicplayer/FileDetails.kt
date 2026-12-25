package app.musicplayer

import org.jaudiotagger.audio.AudioFileIO
import org.json.JSONArray
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** What the File details dialog shows about a song's file, as [[label, value], ...]. Reads the file. */
object FileDetails {
    fun of(t: LibraryIndex.Track): JSONArray {
        val out = JSONArray()
        fun add(label: String, value: Any?) {
            val v = value?.toString()?.trim().orEmpty()
            if (v.isNotEmpty() && v != "-1" && v != "0") out.put(JSONArray().put(label).put(v))
        }
        val f = File(t.path)
        add("File name", t.fileName)
        add("Path", t.path)
        if (f.exists()) {
            add("Size", String.format(Locale.US, "%.2f MB", f.length() / 1048576.0))
            add("Modified", DateFormat.getDateTimeInstance().format(Date(f.lastModified())))
        }
        try {
            val h = AudioFileIO.read(f).audioHeader
            add("Format", h.format)
            add("Bitrate", h.bitRate?.let { "$it kbps" + if (h.isVariableBitRate) " (VBR)" else "" })
            add("Sample rate", h.sampleRate?.let { "$it Hz" })
            add("Bit depth", h.bitsPerSample.takeIf { it > 0 }?.let { "$it bit" })
            add("Lossless", if (h.isLossless) "Yes" else "No")
            val secs = h.preciseTrackLength
            add("Length", String.format(Locale.US, "%d:%06.3f", (secs / 60).toInt(), secs % 60))
        } catch (e: Exception) {
            if (t.durationMs > 0) add("Length", "%d:%02d".format(t.durationMs / 60000, t.durationMs / 1000 % 60))
        }
        return out
    }
}
