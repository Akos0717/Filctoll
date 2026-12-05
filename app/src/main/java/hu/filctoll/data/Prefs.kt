package hu.filctoll.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Settings(
    val trackingEnabled: Boolean = false,
    /** Ennél korábban véget érő órákat nem követünk (a követés bekapcsolásának ideje). */
    val trackingStart: Long = 0,
    /** Statisztikák és a visszamenőleges betöltés kezdete. 0 = az aktuális félév eleje. */
    val statsFrom: Long = 0,
    val calendarIds: Set<Long> = emptySet(),
    /** Vesszővel elválasztott kulcsszavak; ha nem üres, csak az ezeket tartalmazó eseményeket követjük. */
    val keywordFilter: String = "",
    val notifyPresent: Boolean = false,
    /** Csak a gyakorlatokat és laborokat követjük és számoljuk (az előadásokat és az egyebeket nem). */
    val onlyPracticeLab: Boolean = false,
    /** Csak a megadott napokon és idősávban követünk (akkumulátorkímélés). */
    val windowEnabled: Boolean = false,
    /** Az idősáv kezdete és vége, perc éjféltől. */
    val windowFrom: Int = 8 * 60,
    val windowTo: Int = 18 * 60,
    /** A hét napjai, amikor követünk (1 = hétfő … 7 = vasárnap). */
    val windowDays: Set<Int> = setOf(1, 2, 3, 4, 5),
) {
    /** Követjük-e élőben (helyméréssel) a [begin]–[end] órát: belelóg-e az idősávba. */
    fun inWindow(begin: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (!windowEnabled) return true
        val b = Instant.ofEpochMilli(begin).atZone(zone)
        if (b.dayOfWeek.value !in windowDays) return false
        val startMin = b.hour * 60 + b.minute
        val e = Instant.ofEpochMilli(end).atZone(zone)
        val endMin = if (e.toLocalDate() == b.toLocalDate()) e.hour * 60 + e.minute else 24 * 60
        return startMin < windowTo && endMin > windowFrom
    }

    /**
     * Kell-e most a háttérszinkron: az idősávban, és előtte egy órával (hogy a nap első óráit
     * időben beütemezzük), illetve utána fél óráig (az utolsó óra kiértékelése).
     */
    fun activeNow(now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (!windowEnabled) return true
        val t = Instant.ofEpochMilli(now).atZone(zone)
        if (t.dayOfWeek.value !in windowDays) return false
        val min = t.hour * 60 + t.minute
        return min >= windowFrom - 60 && min <= windowTo + 30
    }

    /** Követjük-e az ilyen típusú órákat. */
    fun tracksType(type: CourseType): Boolean =
        !onlyPracticeLab || type == CourseType.PRACTICE || type == CourseType.LAB

    val keywords: List<String>
        get() = keywordFilter.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun matches(title: String): Boolean {
        val words = keywords
        if (words.isEmpty()) return true
        val t = title.lowercase()
        return words.any { t.contains(it) }
    }

    /** Ettől kezdve töltjük be visszamenőleg az órákat és számolunk statisztikát. */
    fun historyFrom(now: Long): Long = if (statsFrom > 0) statsFrom else semesterStart(now)

    companion object {
        /**
         * Az aktuális félév (közelítő) eleje: őszi félév aug. 25-től (a januári vizsgaidőszakkal együtt),
         * tavaszi félév febr. 1-jétől.
         */
        fun semesterStart(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            val d = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val fallStart = LocalDate.of(d.year, 8, 25)
            val start = when {
                !d.isBefore(fallStart) -> fallStart
                d.monthValue == 1 -> fallStart.minusYears(1)
                else -> LocalDate.of(d.year, 2, 1)
            }
            return start.atStartOfDay(zone).toInstant().toEpochMilli()
        }
    }
}

class Prefs private constructor(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val current: Settings get() = _settings.value

    private fun read() = Settings(
        trackingEnabled = sp.getBoolean(K_ENABLED, false),
        trackingStart = sp.getLong(K_START, 0),
        statsFrom = sp.getLong(K_STATS_FROM, 0),
        calendarIds = sp.getStringSet(K_CALENDARS, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet(),
        keywordFilter = sp.getString(K_KEYWORDS, "")!!,
        notifyPresent = sp.getBoolean(K_NOTIFY_PRESENT, false),
        onlyPracticeLab = sp.getBoolean(K_ONLY_PRACTICE_LAB, false),
        windowEnabled = sp.getBoolean(K_WINDOW_ENABLED, false),
        windowFrom = sp.getInt(K_WINDOW_FROM, 8 * 60),
        windowTo = sp.getInt(K_WINDOW_TO, 18 * 60),
        windowDays = sp.getStringSet(K_WINDOW_DAYS, null)?.mapNotNull { it.toIntOrNull() }?.toSet()
            ?: setOf(1, 2, 3, 4, 5),
    )

    @Synchronized
    fun update(block: (Settings) -> Settings) {
        val new = block(current)
        sp.edit {
            putBoolean(K_ENABLED, new.trackingEnabled)
            putLong(K_START, new.trackingStart)
            putLong(K_STATS_FROM, new.statsFrom)
            putStringSet(K_CALENDARS, new.calendarIds.map { it.toString() }.toSet())
            putString(K_KEYWORDS, new.keywordFilter)
            putBoolean(K_NOTIFY_PRESENT, new.notifyPresent)
            putBoolean(K_ONLY_PRACTICE_LAB, new.onlyPracticeLab)
            putBoolean(K_WINDOW_ENABLED, new.windowEnabled)
            putInt(K_WINDOW_FROM, new.windowFrom)
            putInt(K_WINDOW_TO, new.windowTo)
            putStringSet(K_WINDOW_DAYS, new.windowDays.map { it.toString() }.toSet())
        }
        _settings.value = new
    }

    private val typeSp: SharedPreferences =
        context.applicationContext.getSharedPreferences("course_types", Context.MODE_PRIVATE)
    private val _courseTypes = MutableStateFlow(readTypes())

    /** Kézzel beállított óratípusok tárgycím szerint (ahol a felismerés tévedett). */
    val courseTypes: StateFlow<Map<String, CourseType>> = _courseTypes.asStateFlow()

    private fun readTypes(): Map<String, CourseType> = typeSp.all.mapNotNull { (k, v) ->
        CourseType.entries.firstOrNull { it.name == v }?.let { k to it }
    }.toMap()

    /** null: vissza az automatikus felismerésre. */
    @Synchronized
    fun setCourseType(title: String, type: CourseType?) {
        typeSp.edit { if (type == null) remove(title) else putString(title, type.name) }
        _courseTypes.value = readTypes()
    }

    /** Az óra típusa: a kézi beállítás, különben az automatikusan felismert. */
    fun typeOf(title: String): CourseType = courseTypes.value[title] ?: CourseType.detect(title)

    private val locationSp: SharedPreferences =
        context.applicationContext.getSharedPreferences("lesson_locations", Context.MODE_PRIVATE)
    private val _lessonLocations = MutableStateFlow(readLocations())

    /** Kézzel megadott helyszínek ismétlődő órákhoz, [lessonKey] szerint. */
    val lessonLocations: StateFlow<Map<String, String>> = _lessonLocations.asStateFlow()

    private fun readLocations(): Map<String, String> =
        locationSp.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    /** Üres [location]: vissza a naptár szerinti helyszínre. */
    @Synchronized
    fun setLessonLocation(title: String, begin: Long, location: String) {
        val key = lessonKey(title, begin)
        locationSp.edit { if (location.isBlank()) remove(key) else putString(key, location.trim()) }
        _lessonLocations.value = readLocations()
    }

    /** A kézzel megadott helyszín, ha van ilyen az órához (minden héten ugyanazon a napon, ugyanakkor). */
    fun lessonLocation(title: String, begin: Long): String? = lessonLocations.value[lessonKey(title, begin)]

    /** A legutóbb regisztrált geofence-készlet ujjlenyomata és ideje. */
    var geofenceSignature: String
        get() = sp.getString(K_GEOFENCE_SIG, "")!!
        set(value) = sp.edit { putString(K_GEOFENCE_SIG, value) }

    var geofenceRegisteredAt: Long
        get() = sp.getLong(K_GEOFENCE_AT, 0)
        set(value) = sp.edit { putLong(K_GEOFENCE_AT, value) }

    /** Az automatikus frissítés-keresés legutóbbi ideje. */
    var lastUpdateCheck: Long
        get() = sp.getLong(K_LAST_UPDATE_CHECK, 0)
        set(value) = sp.edit { putLong(K_LAST_UPDATE_CHECK, value) }

    companion object {
        private const val K_LAST_UPDATE_CHECK = "last_update_check"
        private const val K_ENABLED = "tracking_enabled"
        private const val K_START = "tracking_start"
        private const val K_STATS_FROM = "stats_from"
        private const val K_CALENDARS = "calendar_ids"
        private const val K_KEYWORDS = "keyword_filter"
        private const val K_NOTIFY_PRESENT = "notify_present"
        private const val K_ONLY_PRACTICE_LAB = "only_practice_lab"
        private const val K_WINDOW_ENABLED = "window_enabled"
        private const val K_WINDOW_FROM = "window_from"
        private const val K_WINDOW_TO = "window_to"
        private const val K_WINDOW_DAYS = "window_days"
        private const val K_GEOFENCE_SIG = "geofence_signature"
        private const val K_GEOFENCE_AT = "geofence_registered_at"

        /**
         * Egy ismétlődő óra azonosítója: tárgycím + a hét napja + kezdési időpont. Így a kézi helyszín
         * a tárgy minden ugyanilyen órájára (pl. minden kedd 10:15) vonatkozik, de a többi órájára nem.
         */
        fun lessonKey(title: String, begin: Long, zone: ZoneId = ZoneId.systemDefault()): String {
            val t = Instant.ofEpochMilli(begin).atZone(zone)
            val name = title.trim().lowercase().replace(Regex("\\s+"), " ")
            return "$name|${t.dayOfWeek.value}|${t.hour * 60 + t.minute}"
        }

        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context).also { instance = it }
            }
    }
}
