package hu.filctoll.ui

import hu.filctoll.data.Attendance
import hu.filctoll.data.Session
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Egy kurzus egy adott napon (pl. hétfőn 12:15-kor). */
data class DayCourse(
    val stats: SubjectStats,
    /** A kurzus szokásos kezdése ezen a napon. */
    val start: LocalTime,
) {
    /** Hányszor hiányozhat még; null, ha nincs megadva korlát. Negatív: túllépve. */
    val remaining: Int? get() = stats.remaining
}

data class DayStats(
    val day: DayOfWeek,
    val courses: List<DayCourse>,
    /** Hány ilyen nap van még hátra (amin ezekből a kurzusokból van óra). */
    val upcomingDays: Int,
) {
    /**
     * Hányszor hagyhatod még ki az egész napot: a nap korlátos, még nem teljesített kurzusai közül
     * a legkisebb maradék (legalább 0). null, ha nincs ilyen kurzus.
     */
    val skippable: Int?
        get() = courses.filter { !it.stats.secured }.mapNotNull { it.remaining }.minOrNull()?.coerceAtLeast(0)

    /** Van korlátos kurzus ezen a napon, és mindegyikből megvan már az elegendő jelenlét. */
    val allSecured: Boolean
        get() = courses.any { it.stats.limit != null } && courses.none { it.stats.limit != null && !it.stats.secured }

    /** Van-e korlát nélküli kurzus ezen a napon. */
    val hasUnlimited: Boolean get() = courses.any { it.stats.limit == null }

    /** A kurzusok közül van-e, amelyiknél már túllépted a korlátot. */
    val exceeded: Boolean get() = courses.any { (it.remaining ?: 0) < 0 }
}

object WeekdayStats {
    /**
     * A hét napjai a [stats] tárgyaival: melyik nap melyik kurzusok vannak (a félév órái alapján),
     * és mennyi hiányzás fér még bele.
     */
    fun compute(
        sessions: List<Session>,
        stats: List<SubjectStats>,
        historyFrom: Long,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<DayStats> {
        val byTitle = stats.associateBy { it.title }
        val relevant = sessions.filter {
            it.title in byTitle && it.begin >= historyFrom && it.effective != Attendance.CANCELLED
        }
        fun local(t: Long) = Instant.ofEpochMilli(t).atZone(zone)

        return DayOfWeek.entries.mapNotNull { day ->
            val onDay = relevant.filter { local(it.begin).dayOfWeek == day }
            if (onDay.isEmpty()) return@mapNotNull null
            val courses = onDay.groupBy { it.title }.map { (title, list) ->
                // A leggyakoribb kezdési idő (ha pl. egyszer áttették, az ne zavarjon be).
                val start = list.groupingBy { local(it.begin).toLocalTime() }.eachCount().maxBy { it.value }.key
                DayCourse(byTitle.getValue(title), start)
            }.sortedBy { it.start }
            val upcoming = onDay.filter { it.begin > now }.map { local(it.begin).toLocalDate() }.distinct().size
            DayStats(day, courses, upcoming)
        }
    }
}
