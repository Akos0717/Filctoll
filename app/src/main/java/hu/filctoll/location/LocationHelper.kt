package hu.filctoll.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import hu.filctoll.util.Permissions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

class LocationHelper(private val context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    /**
     * Friss pozíciót kér; ha nem jön időben, egy legfeljebb 10 perces korábbit ad vissza.
     * Null, ha nincs engedély vagy semmilyen pozíció nem érhető el.
     */
    @SuppressLint("MissingPermission")
    suspend fun current(timeoutMs: Long = 45_000): Location? {
        if (!Permissions.hasAnyLocation(context)) return null
        val priority = if (Permissions.hasFineLocation(context)) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        val request = CurrentLocationRequest.Builder()
            .setPriority(priority)
            .setMaxUpdateAgeMillis(2 * 60_000)
            .setDurationMillis(timeoutMs)
            .build()
        val cts = CancellationTokenSource()
        val fresh = try {
            withTimeoutOrNull(timeoutMs + 5_000) {
                client.getCurrentLocation(request, cts.token).await()
            }
        } catch (e: Exception) {
            null
        } finally {
            cts.cancel()
        }
        if (fresh != null) return fresh

        val last = try {
            client.lastLocation.await()
        } catch (e: Exception) {
            null
        }
        return last?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000 }
    }

    companion object {
        fun distance(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
            val out = FloatArray(1)
            Location.distanceBetween(lat1, lng1, lat2, lng2, out)
            return out[0]
        }
    }
}
