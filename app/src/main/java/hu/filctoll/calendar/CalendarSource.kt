package hu.filctoll.calendar

import android.accounts.Account
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import hu.filctoll.util.Permissions

data class CalendarInfo(
    val id: Long,
    val name: String,
    val account: String,
    val accountType: String,
    val color: Int,
    /** Szinkronizálja-e a rendszer az eseményeit a telefonra. Feliratkozott (URL-es) naptáraknál alapból ki van kapcsolva. */
    val syncEnabled: Boolean,
    /** Órák (nem egész napos események) száma a következő [UPCOMING_DAYS] napban. */
    val upcomingCount: Int,
) {
    companion object {
        const val UPCOMING_DAYS = 14
    }
}

data class CalendarEvent(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val location: String,
    val begin: Long,
    val end: Long,
)

/**
 * A telefon naptár-adatbázisából olvas. A Google Naptár eseményeit a rendszer
 * szinkronizálja ide, így nincs szükség külön Google-bejelentkezésre.
 */
class CalendarSource(private val context: Context) {

    fun calendars(now: Long = System.currentTimeMillis()): List<CalendarInfo> {
        if (!Permissions.hasCalendar(context)) return emptyList()
        val projection = arrayOf(
            Calendars._ID,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_COLOR,
            Calendars.SYNC_EVENTS,
        )
        val raw = mutableListOf<CalendarInfo>()
        context.contentResolver.query(
            Calendars.CONTENT_URI, projection, null, null,
            "${Calendars.ACCOUNT_NAME}, ${Calendars.CALENDAR_DISPLAY_NAME}"
        )?.use { c ->
            while (c.moveToNext()) {
                raw += CalendarInfo(
                    id = c.getLong(0),
                    name = c.getString(1) ?: "(névtelen)",
                    account = c.getString(2) ?: "",
                    accountType = c.getString(3) ?: "",
                    color = c.getInt(4),
                    syncEnabled = c.isNull(5) || c.getInt(5) == 1,
                    upcomingCount = 0,
                )
            }
        }
        if (raw.isEmpty()) return raw
        val counts = events(raw.map { it.id }.toSet(), now, now + CalendarInfo.UPCOMING_DAYS * DAY)
            .groupingBy { it.calendarId }.eachCount()
        return raw.map { it.copy(upcomingCount = counts[it.id] ?: 0) }
    }

    /**
     * Bekapcsolja a naptár szinkronizálását a telefonon, és azonnali szinkronizálást kér.
     * A Google Naptárban URL-ről feliratkozott naptárak (pl. Neptun-export) alapból nincsenek
     * letöltve a telefonra, ezért az app nem látja az eseményeiket.
     * @return sikerült-e (WRITE_CALENDAR engedély kell hozzá).
     */
    fun enableSync(calendar: CalendarInfo): Boolean {
        if (!Permissions.hasCalendarWrite(context)) return false
        val ok = try {
            val values = ContentValues().apply {
                put(Calendars.SYNC_EVENTS, 1)
                put(Calendars.VISIBLE, 1)
            }
            val uri = ContentUris.withAppendedId(Calendars.CONTENT_URI, calendar.id)
            context.contentResolver.update(uri, values, null, null) > 0
        } catch (e: Exception) {
            false
        }
        if (ok) requestSync(calendar)
        return ok
    }

    fun requestSync(calendar: CalendarInfo) {
        if (calendar.account.isBlank() || calendar.accountType.isBlank()) return
        try {
            val extras = Bundle().apply {
                putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
            }
            ContentResolver.requestSync(
                Account(calendar.account, calendar.accountType),
                CalendarContract.AUTHORITY,
                extras,
            )
        } catch (e: Exception) {
            // Nem kritikus: a rendszer magától is szinkronizál később.
        }
    }

    fun events(calendarIds: Set<Long>, from: Long, to: Long): List<CalendarEvent> {
        if (calendarIds.isEmpty() || !Permissions.hasCalendar(context)) return emptyList()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val projection = arrayOf(
            Instances.EVENT_ID,
            Instances.CALENDAR_ID,
            Instances.TITLE,
            Instances.EVENT_LOCATION,
            Instances.BEGIN,
            Instances.END,
            Instances.ALL_DAY,
            Instances.STATUS,
            Instances.SELF_ATTENDEE_STATUS,
        )
        val placeholders = calendarIds.joinToString(",") { "?" }
        val selection = "${Instances.CALENDAR_ID} IN ($placeholders)"
        val args = calendarIds.map { it.toString() }.toTypedArray()

        val result = mutableListOf<CalendarEvent>()
        context.contentResolver.query(uri, projection, selection, args, "${Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext()) {
                val allDay = c.getInt(6) == 1
                val cancelled = !c.isNull(7) && c.getInt(7) == Events.STATUS_CANCELED
                val declined = !c.isNull(8) && c.getInt(8) == Attendees.ATTENDEE_STATUS_DECLINED
                if (allDay || cancelled || declined) continue
                val begin = c.getLong(4)
                val end = c.getLong(5)
                if (end <= begin) continue
                val rawTitle = c.getString(2)?.trim().orEmpty()
                // Neptun-határidők ("... - Feladat - Határidő: 20:00:00") nem órák.
                if (Neptun.isDeadline(rawTitle)) continue
                result += CalendarEvent(
                    eventId = c.getLong(0),
                    calendarId = c.getLong(1),
                    title = Neptun.cleanTitle(rawTitle).ifEmpty { "(névtelen esemény)" },
                    location = c.getString(3)?.trim().orEmpty(),
                    begin = begin,
                    end = end,
                )
            }
        }
        return result
    }

    private companion object {
        const val DAY = 24 * 60 * 60_000L
    }
}
