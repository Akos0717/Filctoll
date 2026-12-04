package hu.filctoll

import hu.filctoll.data.Attendance
import hu.filctoll.data.Detection
import hu.filctoll.data.Session
import hu.filctoll.ui.MainViewModel
import hu.filctoll.ui.WeekdayStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class WeekdayStatsTest {
    private val zone = ZoneId.of("Europe/Budapest")
    private var nextId = 1L

    private fun s(title: String, y: Int, m: Int, d: Int, h: Int, min: Int, att: Attendance? = Attendance.PRESENT): Session {
        val b = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
        return Session(
            eventId = nextId++, calendarId = -1, title = title, location = "",
            begin = b, end = b + 105 * 60_000L,
            detection = if (att == null) Detection.PENDING else Detection.UNKNOWN, confirmed = att,
        )
    }

    @Test
    fun perDayRemainingAndSkippable() {
        val now = LocalDateTime.of(2026, 12, 1, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val sessions = listOf(
            // hétfő: prog előadás (korlát nélkül) + digit labor (korlát 4, 2 hiányzás)
            s("Prog (E1)", 2026, 11, 23, 8, 15), s("Prog (E1)", 2026, 11, 30, 8, 15), s("Prog (E1)", 2026, 12, 7, 8, 15, null),
            s("Digit (L07)", 2026, 11, 23, 13, 15, Attendance.ABSENT), s("Digit (L07)", 2026, 11, 30, 13, 15, Attendance.ABSENT),
            s("Digit (L07)", 2026, 12, 7, 13, 15, null), s("Digit (L07)", 2026, 12, 14, 13, 15, null),
            s("Digit (L07)", 2026, 12, 21, 13, 15, null),
            // kedd: analízis gyakorlat (korlát 4, 1 hiányzás), egyszer áthelyezve 10:15-re
            s("Anal (A07)", 2026, 11, 17, 15, 15), s("Anal (A07)", 2026, 11, 24, 10, 15, Attendance.ABSENT),
            s("Anal (A07)", 2026, 12, 1, 15, 15), s("Anal (A07)", 2026, 12, 8, 15, 15, null),
        )
        val limits = mapOf("Digit (L07)" to 4, "Anal (A07)" to 4)
        val stats = MainViewModel.subjectStats(sessions, limits, 0, now)
        val days = WeekdayStats.compute(sessions, stats, 0, now, zone)

        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), days.map { it.day })
        val mon = days[0]
        assertEquals(listOf("Prog (E1)", "Digit (L07)"), mon.courses.map { it.stats.title })
        assertNull(mon.courses[0].remaining)
        assertEquals(2, mon.courses[1].remaining)
        // Digit: még 2-szer hiányozhat, de 3 óra van hátra → még nincs meg a jelenlét.
        assertEquals(3, mon.courses[1].stats.upcoming)
        assertFalse(mon.courses[1].stats.secured)
        assertEquals(2, mon.skippable)
        assertFalse(mon.allSecured)
        assertEquals(3, mon.upcomingDays)

        // Anal: még 3-szor hiányozhat, és csak 1 óra van hátra → megvan a jelenlét.
        val tue = days[1]
        assertEquals(LocalTime.of(15, 15), tue.courses.single().start)
        assertTrue(tue.courses.single().stats.secured)
        assertTrue(tue.allSecured)
        assertNull(tue.skippable)
        assertEquals(1, tue.upcomingDays)
        assertTrue(days.none { it.exceeded })
    }

    @Test
    fun securedOnlyWithinLimit() {
        val now = LocalDateTime.of(2026, 12, 1, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val sessions = listOf(
            // Elérte a határt (2/2), és van még hátra óra → be kell menni.
            s("Fiz (G1)", 2026, 11, 17, 10, 15, Attendance.ABSENT), s("Fiz (G1)", 2026, 11, 24, 10, 15, Attendance.ABSENT),
            s("Fiz (G1)", 2026, 12, 8, 10, 15, null),
            // Elérte a határt (1/1), de nincs több óra → teljesítve.
            s("Kem (L1)", 2026, 11, 24, 12, 15, Attendance.ABSENT),
            // Túllépte (2/1) → nem teljesítve, akkor sem, ha nincs több óra.
            s("Bio (L2)", 2026, 11, 17, 14, 15, Attendance.ABSENT), s("Bio (L2)", 2026, 11, 24, 14, 15, Attendance.ABSENT),
        )
        val limits = mapOf("Fiz (G1)" to 2, "Kem (L1)" to 1, "Bio (L2)" to 1)
        val stats = MainViewModel.subjectStats(sessions, limits, 0, now).associateBy { it.title }

        assertFalse(stats.getValue("Fiz (G1)").secured)
        assertTrue(stats.getValue("Kem (L1)").secured)
        assertFalse(stats.getValue("Bio (L2)").secured)
    }
}
