package app.musicplayer

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardReadsTest {
    @Test fun readsGoOneAtATime() {
        val reads = CardReads()
        val now = AtomicInteger()
        val most = AtomicInteger()
        (1..8).map {
            thread {
                reads.afterPlayback {
                    most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                    Thread.sleep(5)
                    now.decrementAndGet()
                }
            }
        }.forEach { it.join() }
        assertEquals(1, most.get())
    }

    @Test fun waitsUntilThePlayerIsFed() {
        val reads = CardReads(maxWaitMs = 60_000)
        reads.setHungry(true)
        val done = CountDownLatch(1)
        thread { reads.afterPlayback { done.countDown() } }
        assertFalse(done.await(100, TimeUnit.MILLISECONDS))
        reads.setHungry(false)
        assertTrue(done.await(10, TimeUnit.SECONDS))
    }

    @Test fun theWaitIsSharedNotRepeated() {
        val reads = CardReads(maxWaitMs = 300)
        reads.setHungry(true)
        val start = System.nanoTime()
        // Each would add 300 ms if the wait started over for every read.
        repeat(20) { reads.afterPlayback { } }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms", ms in 250..3_000)
    }

    @Test fun thePlayerNeverWaitsForARead() {
        val reads = CardReads()
        val reading = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val t = thread { reads.afterPlayback { reading.countDown(); finish.await() } }
        reading.await()
        val set = thread { reads.setHungry(true) }
        set.join(10_000)
        assertFalse(set.isAlive)
        finish.countDown()
        t.join()
    }
}
