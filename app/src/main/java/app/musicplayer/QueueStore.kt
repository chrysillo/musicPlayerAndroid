package app.musicplayer

import android.content.Context
import java.io.File
import java.io.IOException

/** Saves the play queue to app storage so it's back after the app is closed; restoring it never plays. */
class QueueStore(private val file: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "queue.txt"))

    fun load(): QueueState = try {
        QueueState.decode(if (file.exists()) file.readText() else null)
    } catch (e: IOException) {
        QueueState.EMPTY
    }

    fun save(state: QueueState) {
        try {
            // Written beside and renamed, so a crash mid-write leaves the last good queue.
            val tmp = File(file.path + ".tmp")
            tmp.writeText(state.encode())
            if (!tmp.renameTo(file)) file.writeText(state.encode())
        } catch (e: IOException) {
            // Storage full: the queue is kept in memory for this run.
        }
    }
}
