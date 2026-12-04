package hu.filctoll.calendar

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/** Egy iCal-esemény egy konkrét előfordulása. */
data class IcsEvent(
    val uid: String,
    val title: String,
    val location: String,
    val begin: Long,
    val end: Long,
)

data class IcsCalendar(
    val name: String?,
    val events: List<IcsEvent>,
)

/**
 * Egyszerű iCalendar (.ics) feldolgozó. Kezeli: sorhajtogatás, UTC / TZID / lebegő időpontok,
 * DURATION, egész napos események (kihagyja), STATUS:CANCELLED, és a gyakori ismétlődéseket
 * (RRULE FREQ=DAILY/WEEKLY, INTERVAL, COUNT, UNTIL, BYDAY; EXDATE; RECURRENCE-ID felülírások).
 */
object IcsParser {
    private val defaultZone: ZoneId = ZoneId.of("Europe/Budapest")
    private val dateTime = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val date = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** Végtelen ismétlődésnél legfeljebb eddig bontjuk ki az előfordulásokat. */
    private const val MAX_OCCURRENCES = 2000

    private class Prop(val name: String, val params: Map<String, String>, val value: String)

    fun looksLikeIcs(text: String): Boolean = text.contains("BEGIN:VCALENDAR", ignoreCase = true)

    fun parse(text: String, from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE): IcsCalendar {
        val lines = unfold(text)
        var calName: String? = null
        var calZone: ZoneId? = null
        val raw = mutableListOf<List<Prop>>()
        var current: MutableList<Prop>? = null
        var depth = 0 // VEVENT-en belüli egyéb komponensek (pl. VALARM)

        for (line in lines) {
            val prop = parseLine(line) ?: continue
            when {
                prop.name == "BEGIN" && prop.value.equals("VEVENT", true) && current == null -> current = mutableListOf()
                prop.name == "END" && prop.value.equals("VEVENT", true) && depth == 0 -> {
                    current?.let { raw += it }
                    current = null
                }
                current != null && prop.name == "BEGIN" -> depth++
                current != null && prop.name == "END" -> depth = maxOf(0, depth - 1)
                current != null && depth == 0 -> current.add(prop)
                current == null && prop.name == "X-WR-CALNAME" -> calName = unescape(prop.value).ifBlank { null }
                current == null && prop.name == "X-WR-TIMEZONE" -> calZone = zoneOf(prop.value)
            }
        }

        val fallbackZone = calZone ?: defaultZone
        val masters = mutableListOf<List<Prop>>()
        val overrides = mutableMapOf<Pair<String, Long>, List<Prop>>()
        for (ev in raw) {
            val rid = ev.firstOrNull { it.name == "RECURRENCE-ID" }
            val uid = ev.firstOrNull { it.name == "UID" }?.value?.trim().orEmpty()
            if (rid != null) {
                val t = parseTime(rid, fallbackZone)?.first ?: continue
                overrides[uid to t] = ev
            } else {
                masters += ev
            }
        }

        val result = mutableListOf<IcsEvent>()
        for (ev in masters) {
            result += expand(ev, fallbackZone, overrides, from, to)
        }
        // Felülírások, amelyek gazdája nincs a fájlban (vagy nem ismétlődő), önállóan is számítanak.
        val emitted = result.map { it.uid to it.begin }.toHashSet()
        for ((key, ev) in overrides) {
            single(ev, fallbackZone)?.let { e ->
                if ((e.uid to e.begin) !in emitted && key !in emitted && e.end > from && e.begin < to) result += e
            }
        }
        return IcsCalendar(calName, result.sortedBy { it.begin })
    }

    private fun expand(
        ev: List<Prop>,
        zone: ZoneId,
        overrides: Map<Pair<String, Long>, List<Prop>>,
        from: Long,
        to: Long,
    ): List<IcsEvent> {
        val base = single(ev, zone) ?: return emptyList()
        val rrule = ev.firstOrNull { it.name == "RRULE" }?.value
        if (rrule == null) {
            return if (base.end > from && base.begin < to) listOf(base) else emptyList()
        }
        val startProp = ev.first { it.name == "DTSTART" }
        val startZone = startProp.params["TZID"]?.let { zoneOf(it) }
            ?: if (startProp.value.endsWith("Z")) ZoneOffset.UTC else zone
        val start = Instant.ofEpochMilli(base.begin).atZone(startZone)
        val duration = base.end - base.begin
        val exdates = ev.filter { it.name == "EXDATE" }.flatMap { p ->
            p.value.split(',').mapNotNull { v -> parseTime(Prop(p.name, p.params, v.trim()), zone)?.first }
        }.toHashSet()

        val result = mutableListOf<IcsEvent>()
        for (occ in occurrences(start, rrule)) {
            val t = occ.toInstant().toEpochMilli()
            if (t >= to) break
            if (t in exdates) continue
            val override = overrides[base.uid to t]
            val e = if (override != null) single(override, zone) else base.copy(begin = t, end = t + duration)
            if (e != null && e.end > from && e.begin < to) result += e
        }
        return result
    }

    /** Az RRULE szerinti kezdőidőpontok (a DTSTART-ot is beleértve), időrendben. */
    private fun occurrences(start: ZonedDateTime, rrule: String): Sequence<ZonedDateTime> = sequence {
        val parts = rrule.split(';').mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i).uppercase() to it.substring(i + 1) else null
        }.toMap()
        val freq = parts["FREQ"]?.uppercase()
        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = parts["COUNT"]?.toIntOrNull()
        val until = parts["UNTIL"]?.let { u ->
            parseTime(Prop("UNTIL", emptyMap(), u), start.zone)?.first
        }
        val byDay = parts["BYDAY"]?.split(',')?.mapNotNull { dayOf(it.takeLast(2)) }?.toSortedSet()
            ?.takeIf { it.isNotEmpty() }

        var emitted = 0
        fun accept(t: ZonedDateTime): Boolean {
            if (until != null && t.toInstant().toEpochMilli() > until) return false
            if (count != null && emitted >= count) return false
            return emitted < MAX_OCCURRENCES
        }

        when (freq) {
            "DAILY" -> {
                var t = start
                while (accept(t)) {
                    yield(t); emitted++
                    t = t.plusDays(interval.toLong())
                }
            }
            "WEEKLY" -> {
                val days = byDay ?: sortedSetOf(start.dayOfWeek)
                var weekStart = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                while (true) {
                    for (d in days) {
                        val t = weekStart.with(TemporalAdjusters.nextOrSame(d))
                        if (t.isBefore(start)) continue
                        if (!accept(t)) return@sequence
                        yield(t); emitted++
                    }
                    weekStart = weekStart.plusWeeks(interval.toLong())
                }
            }
            else -> if (accept(start)) yield(start) // nem támogatott: csak az első előfordulás
        }
    }

    private fun single(ev: List<Prop>, zone: ZoneId): IcsEvent? {
        val startProp = ev.firstOrNull { it.name == "DTSTART" } ?: return null
        val (begin, allDay) = parseTime(startProp, zone) ?: return null
        if (allDay) return null
        if (ev.firstOrNull { it.name == "STATUS" }?.value.equals("CANCELLED", true)) return null
        val end = ev.firstOrNull { it.name == "DTEND" }?.let { parseTime(it, zone)?.first }
            ?: ev.firstOrNull { it.name == "DURATION" }?.let { d ->
                runCatching { begin + Duration.parse(d.value.trim()).toMillis() }.getOrNull()
            }
            ?: return null
        if (end <= begin) return null
        val uid = ev.firstOrNull { it.name == "UID" }?.value?.trim()?.ifEmpty { null } ?: "noid-$begin"
        return IcsEvent(
            uid = uid,
            title = unescape(ev.firstOrNull { it.name == "SUMMARY" }?.value.orEmpty()).trim(),
            location = unescape(ev.firstOrNull { it.name == "LOCATION" }?.value.orEmpty()).trim(),
            begin = begin,
            end = end,
        )
    }

    /** (epoch millis, egész napos-e) */
    private fun parseTime(p: Prop, zone: ZoneId): Pair<Long, Boolean>? {
        val v = p.value.trim()
        return try {
            when {
                p.params["VALUE"].equals("DATE", true) || (v.length == 8 && v.all { it.isDigit() }) ->
                    LocalDate.parse(v, date).atStartOfDay(zone).toInstant().toEpochMilli() to true
                v.endsWith("Z") ->
                    LocalDateTime.parse(v.dropLast(1).take(15), dateTime).toInstant(ZoneOffset.UTC).toEpochMilli() to false
                else -> {
                    val z = p.params["TZID"]?.let { zoneOf(it) } ?: zone
                    LocalDateTime.parse(v.take(15), dateTime).atZone(z).toInstant().toEpochMilli() to false
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun zoneOf(id: String): ZoneId {
        val clean = id.trim().trim('"').removePrefix("/")
        runCatching { return ZoneId.of(clean) }
        // Outlook / Windows-nevek, pl. "Central Europe Standard Time"
        return windowsZones.entries.firstOrNull { clean.contains(it.key, ignoreCase = true) }?.value ?: defaultZone
    }

    private val windowsZones = mapOf(
        "Central Europe" to ZoneId.of("Europe/Budapest"),
        "Central European" to ZoneId.of("Europe/Warsaw"),
        "W. Europe" to ZoneId.of("Europe/Berlin"),
        "Romance" to ZoneId.of("Europe/Paris"),
        "GMT Standard" to ZoneId.of("Europe/London"),
        "UTC" to ZoneOffset.UTC,
    )

    private fun dayOf(code: String): DayOfWeek? = when (code.uppercase()) {
        "MO" -> DayOfWeek.MONDAY
        "TU" -> DayOfWeek.TUESDAY
        "WE" -> DayOfWeek.WEDNESDAY
        "TH" -> DayOfWeek.THURSDAY
        "FR" -> DayOfWeek.FRIDAY
        "SA" -> DayOfWeek.SATURDAY
        "SU" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun unfold(text: String): List<String> {
        val out = mutableListOf<StringBuilder>()
        for (line in text.trimStart(Char(0xFEFF)).split("\r\n", "\n", "\r")) {
            if (line.isEmpty()) continue
            if ((line[0] == ' ' || line[0] == '\t') && out.isNotEmpty()) out.last().append(line, 1, line.length)
            else out += StringBuilder(line)
        }
        return out.map { it.toString() }
    }

    private fun parseLine(line: String): Prop? {
        // A név/paraméterek és az érték határa az első, idézőjelen kívüli kettőspont.
        var inQuotes = false
        var colon = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ':' && !inQuotes) { colon = i; break }
        }
        if (colon <= 0) return null
        val head = line.substring(0, colon).split(';')
        val params = head.drop(1).mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i).uppercase() to it.substring(i + 1).trim('"') else null
        }.toMap()
        return Prop(head[0].trim().uppercase(), params, line.substring(colon + 1))
    }

    private fun unescape(s: String): String =
        s.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")
}
