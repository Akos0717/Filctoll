package hu.filctoll.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import hu.filctoll.data.AppDatabase
import hu.filctoll.data.PlaceEvent
import hu.filctoll.util.launchAsync

class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return
        val entered = when (event.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> true
            Geofence.GEOFENCE_TRANSITION_EXIT -> false
            else -> return
        }
        val placeIds = event.triggeringGeofences.orEmpty()
            .mapNotNull { GeofenceManager.placeIdFrom(it.requestId) }
        if (placeIds.isEmpty()) return
        val now = System.currentTimeMillis()
        launchAsync {
            val dao = AppDatabase.get(context).placeEvents()
            placeIds.forEach { dao.insert(PlaceEvent(placeId = it, time = now, entered = entered)) }
        }
    }
}
