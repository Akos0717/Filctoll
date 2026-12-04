package hu.filctoll.location

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import hu.filctoll.data.Place
import hu.filctoll.data.Prefs
import hu.filctoll.util.Permissions
import kotlinx.coroutines.tasks.await

/**
 * A közelgő órák helyszíneire geofence-t regisztrál. A belépés/kilépés eseményeket a
 * [GeofenceReceiver] menti el, ezek kiegészítik az időzített helyméréseket.
 */
class GeofenceManager(private val context: Context) {
    private val client = LocationServices.getGeofencingClient(context)
    private val prefs = Prefs.get(context)

    private val pendingIntent: PendingIntent by lazy {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        PendingIntent.getBroadcast(context, 0, Intent(context, GeofenceReceiver::class.java), flags)
    }

    @SuppressLint("MissingPermission")
    suspend fun sync(places: List<Place>, now: Long = System.currentTimeMillis()) {
        if (!Permissions.hasFineLocation(context) || !Permissions.hasBackgroundLocation(context)) return
        val targets = places.filter { it.hasCoordinates }.distinctBy { it.id }.take(MAX_GEOFENCES)
        val signature = targets.sortedBy { it.id }.joinToString(";") { "${it.id}:${it.lat}:${it.lng}:${it.radius}" }
        if (signature == prefs.geofenceSignature && now - prefs.geofenceRegisteredAt < REFRESH_INTERVAL) return

        try {
            client.removeGeofences(pendingIntent).await()
        } catch (_: Exception) {
        }
        if (targets.isEmpty()) {
            prefs.geofenceSignature = signature
            prefs.geofenceRegisteredAt = now
            return
        }
        val geofences = targets.map { place ->
            Geofence.Builder()
                .setRequestId(requestIdFor(place.id))
                .setCircularRegion(place.lat!!, place.lng!!, place.radius.coerceAtLeast(MIN_RADIUS))
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                .build()
        }
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofences(geofences)
            .build()
        try {
            client.addGeofences(request, pendingIntent).await()
            prefs.geofenceSignature = signature
            prefs.geofenceRegisteredAt = now
        } catch (_: Exception) {
            // Pl. ki van kapcsolva a helymeghatározás – a következő szinkronizáláskor újrapróbáljuk.
            prefs.geofenceSignature = ""
        }
    }

    /** Újraindítás után a rendszer törli a geofence-eket, ezért újra kell regisztrálni őket. */
    fun invalidate() {
        prefs.geofenceSignature = ""
    }

    companion object {
        private const val MAX_GEOFENCES = 90
        private const val MIN_RADIUS = 100f
        private const val REFRESH_INTERVAL = 6 * 60 * 60_000L
        private const val PREFIX = "place-"

        fun requestIdFor(placeId: Long) = "$PREFIX$placeId"
        fun placeIdFrom(requestId: String): Long? = requestId.removePrefix(PREFIX).toLongOrNull()
    }
}
