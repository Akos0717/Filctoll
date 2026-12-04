package hu.filctoll

import hu.filctoll.data.Attendance
import hu.filctoll.data.Backup
import hu.filctoll.data.Detection
import hu.filctoll.data.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class BackupCsvTest {
    private val zone = ZoneId.of("Europe/Budapest")
    private fun t(h: Int, m: Int) = LocalDateTime.of(2026, 10, 5, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun escapesFields() {
        assertEquals("abc", Backup.csvField("abc"))
        assertEquals("\"a;b\"", Backup.csvField("a;b"))
        assertEquals("\"say \"\"hi\"\"\"", Backup.csvField("say \"hi\""))
    }

    @Test
    fun rowsAndStatus() {
        val s = listOf(
            Session(eventId = 1, calendarId = -1, title = "Analízis 1 (A07)", location = "R507",
                begin = t(10, 15), end = t(12, 0), detection = Detection.ABSENT),
            Session(eventId = 2, calendarId = -1, title = "Prog; labor", location = "IB027",
                begin = t(8, 15), end = t(10, 0), detection = Detection.UNKNOWN, confirmed = Attendance.PRESENT),
        )
        val lines = Backup.toCsv(s, zone).trimStart(Char(0xFEFF)).trimEnd().split("\r\n")
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("Dátum;Kezdés;Vége;Tárgy"))
        assertEquals("2026-10-05;08:15;10:00;\"Prog; labor\";IB027;Jelen;igen;", lines[1])
        assertEquals("2026-10-05;10:15;12:00;Analízis 1 (A07);R507;Hiányzás;nem;", lines[2])
    }
}
