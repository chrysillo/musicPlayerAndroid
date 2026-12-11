package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveTrackerTest {
    @Test fun allSaved() {
        assertEquals(SaveTracker.Result(true, "Saved"), SaveTracker(1).end())
        assertEquals(SaveTracker.Result(true, "Saved 3 songs"), SaveTracker(3).end())
    }

    @Test fun someFailed() {
        val t = SaveTracker(3)
        t.failed()
        assertEquals(SaveTracker.Result(true, "Saved 2, couldn't save 1"), t.end())
    }

    @Test fun allFailedIsNotOk() {
        val one = SaveTracker(1)
        one.failed()
        assertEquals(SaveTracker.Result(false, "Couldn't save the tags"), one.end())
        val two = SaveTracker(2)
        two.failed(); two.failed()
        assertEquals(SaveTracker.Result(false, "Couldn't save any of the 2 songs"), two.end())
    }

    @Test fun endsOnce() {
        val t = SaveTracker(2)
        assertFalse(t.scanned())
        assertTrue(t.scanned())
        assertTrue(t.end() != null)
        // The time limit firing afterwards changes nothing.
        assertNull(t.end())
    }

    @Test fun lockAllowsOneSave() {
        val lock = SaveLock(staleMs = 1000)
        assertTrue(lock.begin(0))
        assertFalse(lock.begin(500))
        lock.finish()
        assertTrue(lock.begin(600))
    }

    @Test fun staleLockIsFreed() {
        val lock = SaveLock(staleMs = 1000)
        assertTrue(lock.begin(0))
        lock.touch(900)
        assertFalse(lock.begin(1500))
        assertTrue(lock.busy(1500))
        assertFalse(lock.busy(1900))
        assertTrue(lock.begin(1900))
    }

    @Test fun resumedEditHoldsTheLock() {
        val lock = SaveLock(staleMs = 1000)
        lock.resume(0)
        assertTrue(lock.busy(10))
        assertFalse(lock.begin(10))
    }
}
