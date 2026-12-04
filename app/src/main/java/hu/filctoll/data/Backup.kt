package hu.filctoll.data

import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class BackupException(message: String) : Exception(message)

data class BackupData(
    val sessions: List<Session>,
    val limits: List<SubjectLimit>,
    val manualSubjects: List<ManualSubject> = emptyList(),
    val exams: List<ExamResult> = emptyList(),
)

data class ImportResult(
    val added: Int,
    val updated: Int,
    val limits: Int,
    val subjects: Int = 0,
    val exams: Int = 0,
)

/** A hiányzások mentése / visszatöltése (JSON), és táblázatos export (CSV). */
object Backup {
    private const val APP = "Filctoll"
    private const val FORMAT = 1
    const val IMPORTED_NOTE = "Importált óra, helyadat nincs róla."

    fun toJson(data: BackupData, now: Long): String {
        val root = JSONObject()
        root.put("app", APP)
        root.put("format", FORMAT)
        root.put("exportedAt", now)
        root.put("sessions", JSONArray().apply {
            data.sessions.forEach { s ->
                put(JSONObject().apply {
                    put("eventId", s.eventId)
                    put("calendarId", s.calendarId)
                    put("title", s.title)
                    put("location", s.location)
                    put("begin", s.begin)
                    put("end", s.end)
                    put("detection", s.detection.name)
                    s.detectionNote?.let { put("detectionNote", it) }
                    s.confirmed?.let { put("confirmed", it.name) }
                })
            }
        })
        root.put("limits", JSONArray().apply {
            data.limits.forEach { l ->
                put(JSONObject().apply {
                    put("title", l.title)
                    put("maxAbsences", l.maxAbsences)
                })
            }
        })
        // A régebbi appverziók ezeket egyszerűen figyelmen kívül hagyják.
        root.put("manualSubjects", ManualStore.subjectsToJson(data.manualSubjects))
        root.put("exams", ManualStore.examsToJson(data.exams))
        return root.toString(1)
    }

    fun fromJson(text: String): BackupData {
        val root = try {
            JSONObject(text.trimStart(Char(0xFEFF)))
        } catch (e: JSONException) {
            throw BackupException("Ez nem a Filctoll mentése (.json).")
        }
        // Más "app" jelölésű, de azonos felépítésű mentést is elfogadunk (a mentés formátuma dönt).
        val looksLikeBackup = root.optString("app") == APP ||
            (root.has("format") && root.optJSONArray("sessions") != null)
        if (!looksLikeBackup) throw BackupException("Ez nem a Filctoll mentése.")
        if (root.optInt("format") > FORMAT) throw BackupException("A mentés újabb appverzióból való – frissítsd az appot.")
        try {
            val arr = root.optJSONArray("sessions") ?: JSONArray()
            val sessions = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Session(
                    eventId = o.getLong("eventId"),
                    calendarId = o.optLong("calendarId"),
                    title = o.getString("title"),
                    location = o.optString("location"),
                    begin = o.getLong("begin"),
                    end = o.getLong("end"),
                    detection = enumOrNull<Detection>(o.optString("detection")) ?: Detection.UNKNOWN,
                    detectionNote = o.optString("detectionNote").ifEmpty { null },
                    confirmed = enumOrNull<Attendance>(o.optString("confirmed")),
                )
            }.filter { it.end > it.begin }
            val la = root.optJSONArray("limits") ?: JSONArray()
            val limits = (0 until la.length()).map { i ->
                val o = la.getJSONObject(i)
                SubjectLimit(o.getString("title"), o.getInt("maxAbsences"))
            }
            val manualSubjects = ManualStore.subjectsFromJson(root.optJSONArray("manualSubjects") ?: JSONArray())
            val exams = ManualStore.examsFromJson(root.optJSONArray("exams") ?: JSONArray())
            return BackupData(sessions, limits, manualSubjects, exams)
        } catch (e: JSONException) {
            throw BackupException("A mentés hibás vagy sérült.")
        }
    }

    /**
     * Egyesíti a mentést a meglévő adatokkal: a már meglévő órákon csak a megerősített állapotot
     * veszi át (ha a mentésben van), a hiányzókat felveszi. Nem töröl semmit.
     */
    suspend fun merge(db: AppDatabase, data: BackupData, now: Long): ImportResult = db.withTransaction {
        val dao = db.sessions()
        var added = 0
        var updated = 0
        for (s in data.sessions) {
            val existing = dao.find(s.eventId, s.begin) ?: dao.findByTitleAt(s.title, s.begin)
            if (existing == null) {
                // Lezajlott, de ki nem értékelt órát ne értékeljen ki utólag (nincs hozzá helyadat).
                val fixed = if (s.detection == Detection.PENDING && s.end <= now) {
                    s.copy(detection = Detection.UNKNOWN, detectionNote = IMPORTED_NOTE)
                } else s
                dao.insert(fixed.copy(id = 0))
                added++
            } else if (s.confirmed != null && s.confirmed != existing.confirmed) {
                dao.confirm(existing.id, s.confirmed)
                updated++
            }
        }
        data.limits.forEach { db.limits().upsert(it) }
        ImportResult(added, updated, data.limits.size)
    }

    private val csvDate = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val csvTime = DateTimeFormatter.ofPattern("HH:mm")

    /** Pontosvesszős, UTF-8 (BOM-mal) CSV, hogy az Excel magyar beállítással is jól nyissa meg. */
    fun toCsv(sessions: List<Session>, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder()
        sb.append(Char(0xFEFF))
        sb.append(listOf("Dátum", "Kezdés", "Vége", "Tárgy", "Helyszín", "Állapot", "Megerősítve", "Megjegyzés").joinToString(";"))
        sb.append("\r\n")
        for (s in sessions.sortedBy { it.begin }) {
            val b = Instant.ofEpochMilli(s.begin).atZone(zone)
            val e = Instant.ofEpochMilli(s.end).atZone(zone)
            val row = listOf(
                csvDate.format(b),
                csvTime.format(b),
                csvTime.format(e),
                s.title,
                s.location,
                statusText(s),
                if (s.confirmed != null) "igen" else "nem",
                s.detectionNote.orEmpty(),
            )
            sb.append(row.joinToString(";") { csvField(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun statusText(s: Session): String = when (s.effective) {
        Attendance.PRESENT -> "Jelen"
        Attendance.ABSENT -> "Hiányzás"
        Attendance.EXCUSED -> "Igazolt hiányzás"
        Attendance.CANCELLED -> "Elmaradt"
        null -> if (s.detection == Detection.PENDING) "Még nem volt" else "Jelöletlen"
    }

    fun csvField(v: String): String =
        if (v.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    private inline fun <reified T : Enum<T>> enumOrNull(name: String): T? =
        enumValues<T>().firstOrNull { it.name == name }
}
