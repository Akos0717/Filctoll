package hu.filctoll

import hu.filctoll.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LessonKeyTest {
    private val zone = ZoneId.of("Europe/Budapest")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun sameWeekdayAndTimeMatchAcrossWeeks() {
        // Kedd 10:15, egy héttel később (téli időszámításra váltáson át is).
        val a = Prefs.lessonKey("Analízis  gyakorlat", at(2026, 10, 20, 10, 15), zone)
        val b = Prefs.lessonKey("analízis gyakorlat", at(2026, 10, 27, 10, 15), zone)
        assertEquals(a, b)
    }

    @Test
    fun otherDayOrTimeDiffers() {
        val base = Prefs.lessonKey("Fizika", at(2026, 12, 1, 10, 15), zone)
        assertNotEquals(base, Prefs.lessonKey("Fizika", at(2026, 12, 2, 10, 15), zone))
        assertNotEquals(base, Prefs.lessonKey("Fizika", at(2026, 12, 1, 12, 15), zone))
        assertNotEquals(base, Prefs.lessonKey("Kémia", at(2026, 12, 1, 10, 15), zone))
    }
}
