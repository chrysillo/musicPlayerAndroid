package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class BuildStampTest {
    @Test fun showsVersionDayMonthAndTime() {
        val at = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 11, 15, 56) }.timeInMillis
        assertEquals("0.1 · 11 Dec 15:56", BuildStamp.format("0.1", at, Locale.UK))
    }
}
