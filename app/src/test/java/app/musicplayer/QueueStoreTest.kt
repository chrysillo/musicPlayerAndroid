package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class QueueStoreTest {
    @get:Rule val dir = TemporaryFolder()

    private val state = QueueState(
        listOf(QueueState.Track("t:content://media/external/audio/media/1", "One", "A"),
            QueueState.Track("t:content://media/external/audio/media/2", "Two", "B")),
        1, 4_000
    )

    @Test fun savesAndLoads() {
        val file = File(dir.root, "queue.txt")
        QueueStore(file).save(state)
        assertEquals(state, QueueStore(file).load())
    }

    @Test fun missingFileIsAnEmptyQueue() {
        assertEquals(QueueState.EMPTY, QueueStore(File(dir.root, "none.txt")).load())
    }

    @Test fun leftoverTempFileDoesNotMatter() {
        val file = File(dir.root, "queue.txt")
        File(file.path + ".tmp").writeText("garbage")
        QueueStore(file).save(state)
        assertEquals(state, QueueStore(file).load())
    }
}
