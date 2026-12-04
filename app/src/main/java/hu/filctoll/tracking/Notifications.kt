package hu.filctoll.tracking

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import hu.filctoll.MainActivity
import hu.filctoll.R
import hu.filctoll.data.Attendance
import hu.filctoll.data.Detection
import hu.filctoll.data.Session
import hu.filctoll.util.Format
import hu.filctoll.util.Permissions

object Notifications {
    private const val CHANNEL_CONFIRM = "confirm"

    fun createChannels(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_CONFIRM,
            "Megerősítések",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Óra után megkérdezi, hogy helyesen ismerte-e fel a jelenlétedet."
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun askConfirmation(context: Context, session: Session) {
        if (!Permissions.hasNotifications(context)) return
        val title = when (session.detection) {
            Detection.ABSENT -> "Kimaradtál? – ${session.title}"
            Detection.PRESENT -> "Ott voltál – ${session.title}"
            else -> "Ott voltál? – ${session.title}"
        }
        val text = buildString {
            append(Format.dayAndTime(session.begin, session.end))
            session.detectionNote?.let { append("\n").append(it) }
        }
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_CONFIRM)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, "Ott voltam", confirmIntent(context, session.id, Attendance.PRESENT))
            .addAction(0, "Hiányoztam", confirmIntent(context, session.id, Attendance.ABSENT))
            .build()
        NotificationManagerCompat.from(context).notify(notificationId(session.id), notification)
    }

    fun cancel(context: Context, sessionId: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(sessionId))
    }

    fun cancelAll(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
    }

    private fun notificationId(sessionId: Long) = (sessionId % Int.MAX_VALUE).toInt()

    private fun confirmIntent(context: Context, sessionId: Long, attendance: Attendance): PendingIntent {
        val intent = Intent(context, ConfirmReceiver::class.java)
            .putExtra(ConfirmReceiver.EXTRA_SESSION, sessionId)
            .putExtra(ConfirmReceiver.EXTRA_ATTENDANCE, attendance.name)
        return PendingIntent.getBroadcast(
            context,
            (sessionId * Attendance.entries.size + attendance.ordinal).toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
