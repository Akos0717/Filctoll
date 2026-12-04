package hu.filctoll.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import hu.filctoll.calendar.CalendarEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

/** Egy rendszeresen (hetente vagy néhány hetente) ismétlődő óra a kézi órarendben. */
data class TimetableSlot(
    val id: Long,
    /** 1 = hétfő … 7 = vasárnap. */
    val day: Int,
    /** Kezdés és vége, perc éjféltől. */
    val from: Int,
    val to: Int,
    val location: String = "",
    /** Hány hetente ismétlődik (1 = minden héten, 2 = kéthetente …). */
    val interval: Int = 1,
    /**
     * Egy olyan hét hétfője (epoch-nap), amelyiken van óra; ehhez képest számoljuk az ismétlődést.
     * Hetente ismétlődő óránál nincs jelentősége.
     */
    val anchorWeek: Long = 0,
) {
    /** Van-e óra a [date] napon. */
    fun occursOn(date: LocalDate): Boolean {
        if (date.dayOfWeek.value != day) return false
        if (interval <= 1) return true
        val weeks = (mondayOf(date) - anchorWeek) / 7
        return Math.floorMod(weeks, interval.toLong()) == 0L
    }

    companion object {
        fun mondayOf(date: LocalDate): Long = date.toEpochDay() - (date.dayOfWeek.value - 1)
    }
}

/** Kézzel felvett tárgy a saját órarendjével. */
data class ManualSubject(
    val id: Long,
    val name: String,
    val slots: List<TimetableSlot> = emptyList(),
)

/** Egy zárthelyi (vagy más számonkérés) eredménye. */
data class ExamResult(
    val id: Long,
    /** A tárgy neve – ugyanaz, mint az órák címe, így a naptárból jött tárgyakhoz is köthető. */
    val subject: String,
    val name: String,
    val score: Double,
    val maxScore: Double,
    /** A számonkérés napja (helyi éjfél), 0 = nincs megadva. */
    val date: Long = 0,
) {
    val percent: Double get() = if (maxScore > 0) score / maxScore * 100 else 0.0
}

/**
 * A kézzel felvett tárgyak, az órarendjük és a ZH-eredmények. A [FeedStore][hu.filctoll.calendar.FeedStore]-hoz
 * hasonlóan a beállításokban (JSON) tároljuk. A kézi órarend órái a naptárakhoz hasonló eseményekként
 * jutnak el a követéshez, így a hiányzáskövetés ugyanúgy működik rájuk.
 */
class ManualStore private constructor(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("manual", Context.MODE_PRIVATE)

    private val _subjects = MutableStateFlow(readSubjects())
    val subjects: StateFlow<List<ManualSubject>> = _subjects.asStateFlow()

    private val _exams = MutableStateFlow(readExams())
    val exams: StateFlow<List<ExamResult>> = _exams.asStateFlow()

    // ---- Tárgyak ----

    @Synchronized
    fun saveSubject(subject: ManualSubject): ManualSubject {
        val list = _subjects.value
        val saved = if (subject.id == 0L) subject.copy(id = nextId(list.map { it.id })) else subject
        val slotIds = list.flatMap { s -> s.slots.map { it.id } }.toMutableList()
        val fixed = saved.copy(slots = saved.slots.map { slot ->
            if (slot.id != 0L) slot else slot.copy(id = nextId(slotIds)).also { slotIds += it.id }
        })
        writeSubjects(if (list.any { it.id == fixed.id }) list.map { if (it.id == fixed.id) fixed else it } else list + fixed)
        return fixed
    }

    @Synchronized
    fun deleteSubject(id: Long) = writeSubjects(_subjects.value.filterNot { it.id == id })

    /** A kézi órarend órái a megadott időszakban, a naptáreseményekkel azonos formában. */
    fun events(from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault()): List<CalendarEvent> =
        timetableEvents(_subjects.value, from, to, zone)

    // ---- ZH-k ----

    @Synchronized
    fun saveExam(exam: ExamResult) {
        val list = _exams.value
        val saved = if (exam.id == 0L) exam.copy(id = nextId(list.map { it.id })) else exam
        writeExams(if (list.any { it.id == saved.id }) list.map { if (it.id == saved.id) saved else it } else list + saved)
    }

    @Synchronized
    fun deleteExam(id: Long) = writeExams(_exams.value.filterNot { it.id == id })

    /** Átnevezéskor / törléskor a tárgy ZH-it is visszük / töröljük. */
    @Synchronized
    fun renameExamSubject(old: String, new: String) =
        writeExams(_exams.value.map { if (it.subject == old) it.copy(subject = new) else it })

    @Synchronized
    fun deleteExamsOf(subject: String) = writeExams(_exams.value.filterNot { it.subject == subject })

    /**
     * Mentésből visszatöltés: a még nem létező (név szerint) tárgyakat és a még nem szereplő
     * (tárgy + név + nap szerint) ZH-kat veszi fel. @return (új tárgyak, új ZH-k)
     */
    @Synchronized
    fun merge(subjects: List<ManualSubject>, exams: List<ExamResult>): Pair<Int, Int> {
        var addedSubjects = 0
        for (s in subjects) {
            if (_subjects.value.any { it.name == s.name }) continue
            saveSubject(s.copy(id = 0, slots = s.slots.map { it.copy(id = 0) }))
            addedSubjects++
        }
        var addedExams = 0
        for (e in exams) {
            if (_exams.value.any { it.subject == e.subject && it.name == e.name && it.date == e.date }) continue
            saveExam(e.copy(id = 0))
            addedExams++
        }
        return addedSubjects to addedExams
    }

    private fun writeSubjects(list: List<ManualSubject>) {
        sp.edit { putString(K_SUBJECTS, subjectsToJson(list).toString()) }
        _subjects.value = list
    }

    private fun writeExams(list: List<ExamResult>) {
        sp.edit { putString(K_EXAMS, examsToJson(list).toString()) }
        _exams.value = list
    }

    private fun readSubjects() = runCatching { subjectsFromJson(JSONArray(sp.getString(K_SUBJECTS, "[]"))) }
        .getOrDefault(emptyList())

    private fun readExams() = runCatching { examsFromJson(JSONArray(sp.getString(K_EXAMS, "[]"))) }
        .getOrDefault(emptyList())

    companion object {
        private const val K_SUBJECTS = "subjects"
        private const val K_EXAMS = "exams"

        /** A kézi órarend óráinak „naptár”-azonosítója (a telefon naptárai pozitívak, az iCal-ok kis negatívak). */
        const val CALENDAR_ID = Long.MIN_VALUE

        // Csak az applicationContext-et tartja, ezért nem szivárog.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: ManualStore? = null

        fun get(context: Context): ManualStore =
            instance ?: synchronized(this) {
                instance ?: ManualStore(context).also { instance = it }
            }

        private fun nextId(ids: List<Long>): Long = (ids.maxOrNull() ?: 0) + 1

        /** Stabil, negatív esemény-azonosító (FNV-1a 64) az óra (idősáv) azonosítója alapján. */
        fun eventIdFor(subjectId: Long, slotId: Long): Long {
            var h = -0x340d631b7bdddcdbL
            for (b in "manual:$subjectId:$slotId".toByteArray(Charsets.UTF_8)) {
                h = h xor (b.toLong() and 0xff)
                h *= 0x100000001b3L
            }
            return h or Long.MIN_VALUE
        }

        fun timetableEvents(
            subjects: List<ManualSubject>,
            from: Long,
            to: Long,
            zone: ZoneId = ZoneId.systemDefault(),
        ): List<CalendarEvent> {
            if (to <= from) return emptyList()
            val first = java.time.Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
            val last = java.time.Instant.ofEpochMilli(to).atZone(zone).toLocalDate()
            val result = mutableListOf<CalendarEvent>()
            var d: LocalDate = first
            while (!d.isAfter(last)) {
                for (s in subjects) for (slot in s.slots) {
                    if (!slot.occursOn(d) || slot.to <= slot.from) continue
                    val begin = d.atStartOfDay(zone).plusMinutes(slot.from.toLong()).toInstant().toEpochMilli()
                    val end = d.atStartOfDay(zone).plusMinutes(slot.to.toLong()).toInstant().toEpochMilli()
                    if (end <= from || begin >= to) continue
                    result += CalendarEvent(
                        eventId = eventIdFor(s.id, slot.id),
                        calendarId = CALENDAR_ID,
                        title = s.name,
                        location = slot.location,
                        begin = begin,
                        end = end,
                    )
                }
                d = d.plusDays(1)
            }
            return result.sortedBy { it.begin }
        }

        fun subjectsToJson(list: List<ManualSubject>) = JSONArray().apply {
            list.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("slots", JSONArray().apply {
                        s.slots.forEach { slot ->
                            put(JSONObject().apply {
                                put("id", slot.id)
                                put("day", slot.day)
                                put("from", slot.from)
                                put("to", slot.to)
                                put("location", slot.location)
                                put("interval", slot.interval)
                                put("anchorWeek", slot.anchorWeek)
                            })
                        }
                    })
                })
            }
        }

        fun subjectsFromJson(arr: JSONArray): List<ManualSubject> = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val slots = o.optJSONArray("slots") ?: JSONArray()
            ManualSubject(
                id = o.getLong("id"),
                name = o.getString("name"),
                slots = (0 until slots.length()).map { j ->
                    val so = slots.getJSONObject(j)
                    TimetableSlot(
                        id = so.getLong("id"),
                        day = so.getInt("day"),
                        from = so.getInt("from"),
                        to = so.getInt("to"),
                        location = so.optString("location"),
                        interval = so.optInt("interval", 1).coerceIn(1, 8),
                        anchorWeek = so.optLong("anchorWeek"),
                    )
                },
            )
        }

        fun examsToJson(list: List<ExamResult>) = JSONArray().apply {
            list.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id)
                    put("subject", e.subject)
                    put("name", e.name)
                    put("score", e.score)
                    put("maxScore", e.maxScore)
                    put("date", e.date)
                })
            }
        }

        fun examsFromJson(arr: JSONArray): List<ExamResult> = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ExamResult(
                id = o.getLong("id"),
                subject = o.getString("subject"),
                name = o.optString("name"),
                score = o.getDouble("score"),
                maxScore = o.getDouble("maxScore"),
                date = o.optLong("date"),
            )
        }

        /** Pontszám megjelenítése: egész szám tizedesjegy nélkül, különben tizedesvesszővel. */
        fun formatScore(v: Double): String {
            val r = (v * 100).roundToLong() / 100.0
            return if (r == Math.floor(r)) r.toLong().toString()
            else r.toString().replace('.', ',').trimEnd('0').trimEnd(',')
        }

        /** „12,5” és „12.5” is elfogadott. */
        fun parseScore(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()
    }
}
