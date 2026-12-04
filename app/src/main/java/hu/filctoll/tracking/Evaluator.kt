package hu.filctoll.tracking

import hu.filctoll.data.Detection
import hu.filctoll.data.LocationSample
import hu.filctoll.data.PlaceEvent
import hu.filctoll.util.Format
import kotlin.math.min

/**
 * Eldönti a helymérések és geofence-események alapján, hogy jelen voltál-e egy órán.
 * Szándékosan egyszerű szabály: ha az óra alatt bármikor a helyszínen voltál, jelenlétnek számít.
 * A tévedéseket a felhasználó utólag javítja.
 */
object Evaluator {
    /** Ennél pontatlanabb mérést nem veszünk figyelembe. */
    const val MAX_ACCURACY = 500f

    /** Ennél régebbi geofence-esemény az óra előtt már nem megbízható. */
    const val GEOFENCE_LOOKBACK = 12 * 60 * 60_000L

    data class Verdict(val detection: Detection, val note: String)

    enum class GeoState { INSIDE, OUTSIDE }

    fun isInside(sample: LocationSample, radius: Float): Boolean =
        sample.distance <= radius + min(sample.accuracy, radius)

    fun geofenceState(begin: Long, end: Long, events: List<PlaceEvent>): GeoState? {
        val sorted = events.sortedBy { it.time }
        // Bármilyen átlépés az óra alatt azt jelenti, hogy közben a körzetben voltál.
        if (sorted.any { it.time in begin..end }) return GeoState.INSIDE
        val before = sorted.lastOrNull { it.time < begin && it.time >= begin - GEOFENCE_LOOKBACK }
            ?: return null
        return if (before.entered) GeoState.INSIDE else GeoState.OUTSIDE
    }

    /**
     * @param radius a helyszín sugara méterben; null, ha az órához nincs ismert helyszín.
     */
    fun evaluate(
        radius: Float?,
        begin: Long,
        end: Long,
        samples: List<LocationSample>,
        events: List<PlaceEvent>,
    ): Verdict {
        if (radius == null) {
            return Verdict(Detection.UNKNOWN, "Nincs helyszín megadva ehhez az órához")
        }
        val reliable = samples.filter { it.accuracy <= MAX_ACCURACY }
        val inside = reliable.count { isInside(it, radius) }
        val geo = geofenceState(begin, end, events)

        return when {
            inside > 0 ->
                Verdict(Detection.PRESENT, "${reliable.size} mérésből $inside a helyszínen volt")
            geo == GeoState.INSIDE ->
                Verdict(Detection.PRESENT, "A telefon a helyszín körzetében járt az óra alatt")
            reliable.isNotEmpty() -> {
                val closest = reliable.minOf { it.distance }
                Verdict(
                    Detection.ABSENT,
                    "${reliable.size} mérésből egyik sem a helyszínen " +
                        "(legközelebb: ${Format.distance(closest)})"
                )
            }
            geo == GeoState.OUTSIDE ->
                Verdict(Detection.ABSENT, "Nem léptél be a helyszín körzetébe")
            samples.isNotEmpty() ->
                Verdict(Detection.UNKNOWN, "Csak pontatlan helyadat volt elérhető")
            else ->
                Verdict(Detection.UNKNOWN, "Nem sikerült helyadatot szerezni")
        }
    }

    /** Mérési időpontok egy órán belül: elején, közepén, végén (rövid óránál csak középen). */
    fun checkpoints(begin: Long, end: Long): List<Long> {
        val duration = end - begin
        if (duration <= 20 * 60_000L) return listOf(begin + duration / 2)
        val edge = min(10 * 60_000L, duration / 5)
        return listOf(begin + edge, begin + duration / 2, end - edge)
    }
}
