package hu.filctoll

import hu.filctoll.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SemesterTest {
    private val zone = ZoneId.of("Europe/Budapest")

    private fun start(y: Int, m: Int, d: Int): LocalDate {
        val now = LocalDate.of(y, m, d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val millis = Settings.semesterStart(now, zone)
        return java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }

    @Test
    fun fallSemester() {
        assertEquals(LocalDate.of(2026, 8, 25), start(2026, 12, 1))
        assertEquals(LocalDate.of(2026, 8, 25), start(2026, 9, 10))
        assertEquals(LocalDate.of(2026, 8, 25), start(2027, 1, 20)) // vizsgaidőszak
    }

    @Test
    fun springSemester() {
        assertEquals(LocalDate.of(2027, 2, 1), start(2027, 2, 10))
        assertEquals(LocalDate.of(2027, 2, 1), start(2027, 6, 30))
        assertEquals(LocalDate.of(2027, 2, 1), start(2027, 8, 24))
    }

    @Test
    fun explicitStartWins() {
        val s = Settings(statsFrom = 12345L)
        assertEquals(12345L, s.historyFrom(System.currentTimeMillis()))
    }
}
