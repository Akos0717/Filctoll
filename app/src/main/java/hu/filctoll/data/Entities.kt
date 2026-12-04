package hu.filctoll.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import hu.filctoll.location.BmeRooms

/** Amit az app a helyadatok alapján magától megállapított. */
enum class Detection { PENDING, PRESENT, ABSENT, UNKNOWN }

/** Amit a felhasználó utólag megerősített / javított. */
enum class Attendance { PRESENT, ABSENT, EXCUSED, CANCELLED }

enum class PlaceSource { GEOCODED, MANUAL, UNRESOLVED }

/** Egy naptári esemény (óra) egy konkrét előfordulása. */
@Entity(
    tableName = "sessions",
    indices = [Index(value = ["eventId", "begin"], unique = true), Index("begin")]
)
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val location: String,
    val begin: Long,
    val end: Long,
    val detection: Detection = Detection.PENDING,
    val detectionNote: String? = null,
    val confirmed: Attendance? = null,
) {
    /** A megerősített állapot, ha van; különben az automatikus. */
    val effective: Attendance?
        get() = confirmed ?: when (detection) {
            Detection.PRESENT -> Attendance.PRESENT
            Detection.ABSENT -> Attendance.ABSENT
            else -> null
        }

    val needsConfirmation: Boolean
        get() = confirmed == null && detection != Detection.PENDING

    /** Visszamenőleg (a követés előttről) betöltött óra, amiről nincs helyadat. */
    val isBackfilled: Boolean
        get() = detection == Detection.UNKNOWN && detectionNote == BACKFILL_NOTE

    companion object {
        const val BACKFILL_NOTE = "Visszamenőleg betöltve, helyadat nincs róla – jelöld be kézzel."
    }
}

/** Egy helymérés egy óra alatt. A "bent volt-e" döntést kiértékeléskor hozzuk meg. */
@Entity(
    tableName = "samples",
    indices = [Index("sessionId")],
    foreignKeys = [
        ForeignKey(
            entity = Session::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocationSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val time: Long,
    val distance: Float,
    val accuracy: Float,
)

/**
 * Helyszín. A [key] a naptáresemény helyszín-szövegéből képzett kulcs,
 * vagy [DEFAULT_KEY] az alapértelmezett helyszínhez.
 */
@Entity(tableName = "places", indices = [Index(value = ["key"], unique = true)])
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val label: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val address: String? = null,
    val radius: Float = DEFAULT_RADIUS,
    val source: PlaceSource = PlaceSource.UNRESOLVED,
    val lastAttempt: Long = 0,
) {
    val hasCoordinates: Boolean get() = lat != null && lng != null
    val isDefault: Boolean get() = key == DEFAULT_KEY

    companion object {
        const val DEFAULT_KEY = "__default__"
        const val DEFAULT_RADIUS = 150f

        /** BME-teremkódoknál (Neptun) az épület a kulcs, így egy épület termei közös helyszínt kapnak. */
        fun keyFor(location: String): String =
            BmeRooms.building(location)?.let { "bme:${it.code.lowercase()}" }
                ?: location.trim().lowercase().replace(Regex("\\s+"), " ")

        fun labelFor(location: String): String =
            BmeRooms.building(location)?.label ?: location.trim()

        fun geocodeQueryFor(location: String): String =
            BmeRooms.building(location)?.query ?: location.trim()
    }
}

/** Geofence-átlépés (belépés / kilépés egy helyszín körzetébe). */
@Entity(tableName = "place_events", indices = [Index(value = ["placeId", "time"])])
data class PlaceEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val placeId: Long,
    val time: Long,
    val entered: Boolean,
)

@Entity(tableName = "subject_limits")
data class SubjectLimit(
    @PrimaryKey val title: String,
    val maxAbsences: Int,
)
