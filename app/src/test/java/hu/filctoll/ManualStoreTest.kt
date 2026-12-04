package hu.filctoll

import hu.filctoll.data.Attendance
import hu.filctoll.data.ExamResult
import hu.filctoll.data.ManualStore
import hu.filctoll.data.ManualSubject
import hu.filctoll.data.TimetableSlot
import hu.filctoll.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ManualStoreTest {
    private val zone = ZoneId.of("Europe/Budapest")
    private fun t(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private val analizis = ManualSubject(
        id = 1, name = "Analízis gyakorlat",
        slots = listOf(
            TimetableSlot(id = 1, day = 1, from = 8 * 60 + 15, to = 10 * 60, location = "E405"),
            TimetableSlot(id = 2, day = 4, from = 12 * 60 + 15, to = 14 * 60),
        ),
    )

    @Test
    fun weeklySlotsBecomeEvents() {
        // 2026. dec. 7. hétfő – dec. 13. vasárnap
        val events = ManualStore.timetableEvents(listOf(analizis), t(2026, 12, 7), t(2026, 12, 14), zone)
        assertEquals(2, events.size)
        assertEquals(t(2026, 12, 7, 8, 15), events[0].begin)
        assertEquals(t(2026, 12, 7, 10, 0), events[0].end)
        assertEquals("E405", events[0].location)
        assertEquals(t(2026, 12, 10, 12, 15), events[1].begin)
        assertTrue(events.all { it.calendarId == ManualStore.CALENDAR_ID && it.title == "Analízis gyakorlat" })
        // Ugyanaz az óra minden héten ugyanazt az esemény-azonosítót kapja (mint egy ismétlődő naptáresemény).
        val next = ManualStore.timetableEvents(listOf(analizis), t(2026, 12, 14), t(2026, 12, 15), zone)
        assertEquals(events[0].eventId, next.single().eventId)
        assertTrue(events[0].eventId != events[1].eventId)
    }

    @Test
    fun everyOtherWeek() {
        // Kéthetente szerdán, a 2026. dec. 7-i héttől (dec. 9. szerda az egyik alkalom).
        val monday = TimetableSlot.mondayOf(java.time.LocalDate.of(2026, 12, 9))
        val lab = ManualSubject(
            id = 2, name = "Labor",
            slots = listOf(TimetableSlot(id = 3, day = 3, from = 14 * 60, to = 17 * 60, interval = 2, anchorWeek = monday)),
        )
        val events = ManualStore.timetableEvents(listOf(lab), t(2026, 11, 23), t(2027, 1, 4), zone)
        assertEquals(
            listOf(t(2026, 11, 25, 14), t(2026, 12, 9, 14), t(2026, 12, 23, 14)),
            events.map { it.begin },
        )
        // Háromhetente: dec. 9., dec. 30.
        val three = lab.copy(slots = lab.slots.map { it.copy(interval = 3) })
        assertEquals(
            listOf(t(2026, 12, 9, 14), t(2026, 12, 30, 14)),
            ManualStore.timetableEvents(listOf(three), t(2026, 12, 1), t(2027, 1, 10), zone).map { it.begin },
        )
    }

    @Test
    fun rangeBoundsAreRespected() {
        // Hétfő 9:00-tól: a 8:15-ös óra még tart, ezért benne van; 10:00 után már nem.
        assertEquals(1, ManualStore.timetableEvents(listOf(analizis), t(2026, 12, 7, 9), t(2026, 12, 7, 23), zone).size)
        assertEquals(0, ManualStore.timetableEvents(listOf(analizis), t(2026, 12, 7, 10), t(2026, 12, 7, 23), zone).size)
    }

    @Test
    fun dstChangeKeepsLocalTime() {
        // 2027. márc. 29. hétfő, az óraátállítás (márc. 28.) utáni nap.
        val e = ManualStore.timetableEvents(listOf(analizis), t(2027, 3, 29), t(2027, 3, 30), zone).single()
        assertEquals(t(2027, 3, 29, 8, 15), e.begin)
    }

    @Test
    fun examPercent() {
        assertEquals(58.33, ExamResult(3, "Analízis", "1. ZH", 17.5, 30.0).percent, 0.01)
        assertEquals(0.0, ExamResult(4, "Analízis", "2. ZH", 5.0, 0.0).percent, 0.0)
    }

    @Test
    fun scoreFormatting() {
        assertEquals(12.5, ManualStore.parseScore("12,5")!!, 0.0)
        assertEquals(12.5, ManualStore.parseScore(" 12.5 ")!!, 0.0)
        assertNull(ManualStore.parseScore("abc"))
        assertEquals("12,5", ManualStore.formatScore(12.5))
        assertEquals("30", ManualStore.formatScore(30.0))
        assertEquals("7,25", ManualStore.formatScore(7.25))
    }

    @Test
    fun manualSubjectWithoutSessionsIsListed() {
        val stats = MainViewModel.subjectStats(
            sessions = emptyList(), limits = mapOf("Új tárgy" to 3), statsFrom = 0, now = t(2026, 12, 4),
            extraTitles = listOf("Új tárgy"),
        )
        val s = stats.single()
        assertEquals("Új tárgy", s.title)
        assertEquals(0, s.absent)
        assertEquals(3, s.remaining)
        assertTrue(Attendance.entries.isNotEmpty())
    }
}
