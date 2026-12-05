package hu.filctoll.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY begin DESC")
    fun observeAll(): Flow<List<Session>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun get(id: Long): Session?

    @Query("SELECT * FROM sessions WHERE eventId = :eventId AND begin = :begin")
    suspend fun find(eventId: Long, begin: Long): Session?

    /** Importáláskor: más telefonon más az esemény-azonosító, ezért cím + kezdés alapján is keresünk. */
    @Query("SELECT * FROM sessions WHERE title = :title AND begin = :begin LIMIT 1")
    suspend fun findByTitleAt(title: String, begin: Long): Session?

    @Query("SELECT * FROM sessions ORDER BY begin")
    suspend fun all(): List<Session>

    @Query("SELECT * FROM sessions WHERE `end` > :from AND begin < :to ORDER BY begin")
    suspend fun inRange(from: Long, to: Long): List<Session>

    @Query("SELECT * FROM sessions WHERE detection = 'PENDING' AND `end` <= :now")
    suspend fun dueForEvaluation(now: Long): List<Session>

    @Insert
    suspend fun insert(session: Session): Long

    @Update
    suspend fun update(session: Session)

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE sessions SET confirmed = :attendance WHERE id = :id")
    suspend fun confirm(id: Long, attendance: Attendance?)

    @Query("UPDATE sessions SET detection = :detection, detectionNote = :note WHERE id = :id")
    suspend fun setDetection(id: Long, detection: Detection, note: String?)

    @Query(
        """UPDATE sessions SET confirmed = CASE detection WHEN 'PRESENT' THEN 'PRESENT' ELSE 'ABSENT' END
           WHERE confirmed IS NULL AND detection IN ('PRESENT', 'ABSENT')"""
    )
    suspend fun acceptAllDetections()

    /** Kézi tárgy átnevezése: az órái (a már jelöltek is) az új nevet kapják. */
    @Query("UPDATE sessions SET title = :newTitle WHERE calendarId = :calendarId AND title = :oldTitle")
    suspend fun renameIn(calendarId: Long, oldTitle: String, newTitle: String)

    @Query("DELETE FROM sessions WHERE calendarId = :calendarId AND title = :title")
    suspend fun deleteIn(calendarId: Long, title: String): Int

    @Query("SELECT * FROM sessions WHERE title = :title")
    suspend fun withTitle(title: String): List<Session>

    @Query("SELECT COUNT(*) FROM sessions WHERE title = :title")
    suspend fun countWithTitle(title: String): Int

    @Query("SELECT * FROM sessions WHERE detection = 'UNKNOWN' AND detectionNote = :note AND confirmed IS NULL")
    suspend fun unconfirmedWithNote(note: String): List<Session>

    @Query(
        """UPDATE sessions SET confirmed = :attendance
           WHERE confirmed IS NULL AND detection = 'UNKNOWN' AND detectionNote = :note"""
    )
    suspend fun confirmAllWithNote(note: String, attendance: Attendance): Int
}

@Dao
interface SampleDao {
    @Insert
    suspend fun insert(sample: LocationSample)

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY time")
    suspend fun forSession(sessionId: Long): List<LocationSample>

    @Query("SELECT COUNT(*) FROM samples WHERE sessionId = :sessionId")
    suspend fun countForSession(sessionId: Long): Int
}

@Dao
interface PlaceDao {
    @Query("SELECT * FROM places ORDER BY CASE WHEN `key` = '__default__' THEN 0 ELSE 1 END, label COLLATE NOCASE")
    fun observeAll(): Flow<List<Place>>

    @Query("SELECT * FROM places")
    suspend fun all(): List<Place>

    @Query("SELECT * FROM places WHERE `key` = :key")
    suspend fun byKey(key: String): Place?

    @Query("SELECT * FROM places WHERE id = :id")
    suspend fun byId(id: Long): Place?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(place: Place): Long

    @Update
    suspend fun update(place: Place)

    @Query("DELETE FROM places WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PlaceEventDao {
    @Insert
    suspend fun insert(event: PlaceEvent)

    @Query("SELECT * FROM place_events WHERE placeId = :placeId AND time BETWEEN :from AND :to ORDER BY time")
    suspend fun between(placeId: Long, from: Long, to: Long): List<PlaceEvent>

    @Query("DELETE FROM place_events WHERE time < :before")
    suspend fun deleteOlderThan(before: Long)
}

@Dao
interface SubjectLimitDao {
    @Query("SELECT * FROM subject_limits")
    fun observeAll(): Flow<List<SubjectLimit>>

    @Query("SELECT * FROM subject_limits")
    suspend fun all(): List<SubjectLimit>

    @Query("SELECT * FROM subject_limits WHERE title = :title")
    suspend fun get(title: String): SubjectLimit?

    @Upsert
    suspend fun upsert(limit: SubjectLimit)

    @Query("DELETE FROM subject_limits WHERE title = :title")
    suspend fun delete(title: String)
}
