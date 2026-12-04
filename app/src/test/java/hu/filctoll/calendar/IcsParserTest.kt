package hu.filctoll.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class IcsParserTest {
    private val bp = ZoneId.of("Europe/Budapest")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(bp).toInstant().toEpochMilli()

    @Test
    fun parsesNeptunExport() {
        // A Neptun formátuma: UTC-időpontok, alkalmanként külön esemény, üres sorok a mezők között.
        val ics = """
            BEGIN:VCALENDAR
            PRODID: -//Microsoft Corporation//Outlook 12.0 MIMEDIR//EN
            VERSION:2.0
            X-WR-TIMEZONE:Europe/Budapest
            X-WR-CALNAME:Neptun
            BEGIN:VEVENT
            DTSTART:20261202T071500Z
            DTEND:20261202T090000Z
            LOCATION:E306ab
            UID:SDA4adff829-0000-0000-0000-000000000000

            DESCRIPTION:
            SUMMARY:Tanköri foglalkozás 1 ( - I07) - Tanóra
            END:VEVENT
            BEGIN:VEVENT
            DTSTART:20261201T170000Z
            DTEND:20261201T190000Z
            UID:SDA4adff82a-0000-0000-0000-000000000000
            SUMMARY:Zárthelyi (összegző értékelés) - Feladat - Határidő: 20:00:00
            END:VEVENT
            END:VCALENDAR
        """.trimIndent().replace("\n", "\r\n")

        val cal = IcsParser.parse(ics)
        assertEquals("Neptun", cal.name)
        assertEquals(2, cal.events.size)
        val lesson = cal.events.last()
        assertEquals("Tanköri foglalkozás 1 ( - I07) - Tanóra", lesson.title)
        assertEquals("E306ab", lesson.location)
        assertEquals(at("2026-12-02T08:15"), lesson.begin)
        assertEquals(at("2026-12-02T10:00"), lesson.end)
    }

    @Test
    fun expandsWeeklyRecurrenceWithExceptions() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:abc
            DTSTART;TZID=Europe/Budapest:20261005T101500
            DTEND;TZID=Europe/Budapest:20261005T120000
            RRULE:FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20261031T235959Z
            EXDATE;TZID=Europe/Budapest:20261012T101500
            SUMMARY:Algoritmusok\, előadás
            LOCATION:IB028
            BEGIN:VALARM
            TRIGGER:-PT10M
            END:VALARM
            END:VEVENT
            BEGIN:VEVENT
            UID:abc
            RECURRENCE-ID;TZID=Europe/Budapest:20261014T101500
            DTSTART;TZID=Europe/Budapest:20261014T140000
            DTEND;TZID=Europe/Budapest:20261014T154500
            SUMMARY:Algoritmusok\, előadás (áthelyezve)
            END:VEVENT
            BEGIN:VEVENT
            UID:allday
            DTSTART;VALUE=DATE:20261010
            DTEND;VALUE=DATE:20261011
            SUMMARY:Egész napos
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val events = IcsParser.parse(ics).events
        // okt. 5, 7, (12 kihagyva), 14 áthelyezve, 19, 21, 26, 28 → 7 alkalom; az egész napos kimarad.
        assertEquals(7, events.size)
        assertEquals("Algoritmusok, előadás", events.first().title)
        assertEquals(at("2026-10-05T10:15"), events.first().begin)
        assertTrue(events.none { it.begin == at("2026-10-12T10:15") })
        val moved = events.single { it.title.contains("áthelyezve") }
        assertEquals(at("2026-10-14T14:00"), moved.begin)
        // Téli időszámítás (okt. 25.) után is 10:15 helyi idő.
        assertTrue(events.any { it.begin == at("2026-10-26T10:15") })
    }

    @Test
    fun handlesFoldedLinesAndDuration() {
        val ics = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:x\r\nDTSTART:20261203T090000\r\n" +
            "DURATION:PT1H30M\r\nSUMMARY:Hosszú\r\n  név\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val e = IcsParser.parse(ics).events.single()
        assertEquals("Hosszú név", e.title)
        assertEquals(at("2026-12-03T09:00"), e.begin)
        assertEquals(90 * 60_000L, e.end - e.begin)
    }
}
