package hu.filctoll

import hu.filctoll.data.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TrackingWindowTest {
    private val zone = ZoneId.of("Europe/Budapest")

    // 2026. dec. 7. hétfő, dec. 12. szombat
    private fun at(day: Int, h: Int, m: Int = 0) =
        LocalDate.of(2026, 12, day).atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val s = Settings(windowEnabled = true, windowFrom = 8 * 60, windowTo = 18 * 60, windowDays = setOf(1, 2, 3, 4, 5))

    @Test
    fun disabledWindowTracksEverything() {
        val off = s.copy(windowEnabled = false)
        assertTrue(off.inWindow(at(12, 20), at(12, 22), zone))
        assertTrue(off.activeNow(at(12, 3), zone))
    }

    @Test
    fun classesInsideOrOverlappingAreTracked() {
        assertTrue(s.inWindow(at(7, 10, 15), at(7, 12), zone))
        assertTrue(s.inWindow(at(7, 7, 30), at(7, 9), zone)) // belelóg a kezdetbe
        assertTrue(s.inWindow(at(7, 17), at(7, 19), zone)) // belelóg a végébe
    }

    @Test
    fun classesOutsideAreNotTracked() {
        assertFalse(s.inWindow(at(7, 18), at(7, 20), zone)) // pont a vége után kezdődik
        assertFalse(s.inWindow(at(7, 6), at(7, 8), zone)) // pont a kezdetkor ér véget
        assertFalse(s.inWindow(at(12, 10), at(12, 12), zone)) // szombat
    }

    @Test
    fun backgroundSyncHasMargins() {
        assertTrue(s.activeNow(at(7, 7, 0), zone)) // egy órával előtte
        assertFalse(s.activeNow(at(7, 6, 59), zone))
        assertTrue(s.activeNow(at(7, 18, 30), zone)) // fél órával utána
        assertFalse(s.activeNow(at(7, 18, 31), zone))
        assertFalse(s.activeNow(at(12, 12), zone)) // szombat
    }
}
