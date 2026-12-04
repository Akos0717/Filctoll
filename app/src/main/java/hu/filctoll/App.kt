package hu.filctoll

import android.app.Application
import hu.filctoll.tracking.Notifications
import hu.filctoll.tracking.Scheduler

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        Scheduler.schedulePeriodic(this)
    }
}
