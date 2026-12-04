package hu.filctoll.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import hu.filctoll.data.AppDatabase
import hu.filctoll.data.Place
import hu.filctoll.data.PlaceSource
import hu.filctoll.data.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

/**
 * A naptáresemények helyszín-szövegét koordinátákká alakítja (Geocoder), és eltárolja,
 * hogy a felhasználó később kézzel pontosíthassa.
 */
class PlaceResolver(private val context: Context) {
    private val dao = AppDatabase.get(context).places()

    /** Gondoskodik róla, hogy létezzen bejegyzés a helyszínhez, és ha lehet, legyen koordinátája. */
    suspend fun ensure(location: String, now: Long = System.currentTimeMillis()) {
        if (location.isBlank()) return
        val key = Place.keyFor(location)
        var place = dao.byKey(key)
        if (place == null) {
            dao.insert(Place(key = key, label = Place.labelFor(location)))
            place = dao.byKey(key) ?: return
        }
        if (place.source != PlaceSource.UNRESOLVED) return
        if (now - place.lastAttempt < RETRY_INTERVAL) return

        val address = geocode(Place.geocodeQueryFor(location))
        dao.update(
            if (address != null) {
                place.copy(
                    lat = address.latitude,
                    lng = address.longitude,
                    address = address.getAddressLine(0),
                    source = PlaceSource.GEOCODED,
                    lastAttempt = now,
                )
            } else {
                place.copy(lastAttempt = now)
            }
        )
    }

    /**
     * Az órához tartozó helyszín: a saját helyszíne, ha van koordinátája,
     * különben az alapértelmezett helyszín (ha be van állítva).
     */
    suspend fun placeFor(session: Session): Place? {
        if (session.location.isNotBlank()) {
            dao.byKey(Place.keyFor(session.location))?.takeIf { it.hasCoordinates }?.let { return it }
        }
        return dao.byKey(Place.DEFAULT_KEY)?.takeIf { it.hasCoordinates }
    }

    private suspend fun geocode(query: String): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.forLanguageTag("hu-HU"))
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocationName(query, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocationName(query, 1)?.firstOrNull()
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        private const val RETRY_INTERVAL = 6 * 60 * 60_000L
    }
}
