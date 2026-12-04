package hu.filctoll.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import hu.filctoll.data.Attendance
import hu.filctoll.location.GeofenceManager
import hu.filctoll.util.launchAsync

/** Az értesítés "Ott voltam" / "Hiányoztam" gombjai. */
class ConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getLongExtra(EXTRA_SESSION, -1)
        val attendance = intent.getStringExtra(EXTRA_ATTENDANCE)
            ?.let { runCatching { Attendance.valueOf(it) }.getOrNull() }
        if (sessionId < 0 || attendance == null) return
        launchAsync { Tracker(context).confirm(sessionId, attendance) }
    }

    companion object {
        const val EXTRA_SESSION = "session_id"
        const val EXTRA_ATTENDANCE = "attendance"
    }
}

/** Újraindítás / frissítés után újraregisztráljuk a geofence-eket és az ütemezést. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        GeofenceManager(context).invalidate()
        Scheduler.schedulePeriodic(context)
        Scheduler.syncSoon(context)
    }
}
