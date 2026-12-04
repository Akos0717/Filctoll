package hu.filctoll.tracking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import hu.filctoll.data.Prefs
import java.util.concurrent.TimeUnit

/** Naptár szinkronizálása, mérések ütemezése, lejárt órák kiértékelése. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Az időszakos szinkron az idősávon kívül pihen (a kiértékelések külön, időzítve futnak).
        val periodic = PERIODIC_TAG in tags
        val settings = Prefs.get(applicationContext).current
        if (periodic && !settings.activeNow(System.currentTimeMillis())) return Result.success()
        Tracker(applicationContext).sync()
        return Result.success()
    }

    companion object {
        const val PERIODIC_TAG = "periodic"
    }
}

/** Egyetlen helymérés egy óra alatt. */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getLong(KEY_SESSION, -1)
        if (sessionId >= 0) Tracker(applicationContext).check(sessionId)
        return Result.success()
    }

    companion object {
        const val KEY_SESSION = "session_id"
    }
}

object Scheduler {
    private const val PERIODIC = "periodic-sync"

    /**
     * A 15 percenkénti háttérszinkron csak bekapcsolt követésnél fut; kikapcsolva az app
     * egyáltalán nem ébred fel a háttérben (megnyitáskor szinkronizál).
     */
    fun schedulePeriodic(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!Prefs.get(context).current.trackingEnabled) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .addTag(SyncWorker.PERIODIC_TAG)
            .build()
        // UPDATE: a régi (címke nélküli) kérést is lecseréli, az ütemezés megtartásával.
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun syncSoon(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "sync-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<SyncWorker>().build()
        )
    }

    fun scheduleCheck(context: Context, sessionId: Long, tag: String, delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<CheckWorker>()
            .setInitialDelay(delayMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(CheckWorker.KEY_SESSION to sessionId))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("check-$sessionId-$tag", ExistingWorkPolicy.KEEP, request)
    }

    fun scheduleEvaluation(context: Context, sessionId: Long, end: Long, delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInitialDelay(delayMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("evaluate-$sessionId-$end", ExistingWorkPolicy.KEEP, request)
    }
}
