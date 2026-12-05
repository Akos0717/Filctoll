package hu.filctoll.tracking

import android.content.Context
import hu.filctoll.calendar.CalendarSource
import hu.filctoll.calendar.FeedStore
import hu.filctoll.data.AppDatabase
import hu.filctoll.data.Attendance
import hu.filctoll.data.Detection
import hu.filctoll.data.LocationSample
import hu.filctoll.data.ManualStore
import hu.filctoll.data.Place
import hu.filctoll.data.PlaceSource
import hu.filctoll.data.Prefs
import hu.filctoll.data.Session
import hu.filctoll.data.Settings
import hu.filctoll.location.GeofenceManager
import hu.filctoll.location.LocationHelper
import hu.filctoll.location.PlaceResolver
import hu.filctoll.util.Permissions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max

/**
 * Az app "agya": naptárból órákat importál, méréseket ütemez, majd az óra végén
 * kiértékel és megerősítést kér.
 */
class Tracker(context: Context) {
    private val context = context.applicationContext
    private val db = AppDatabase.get(this.context)
    private val prefs = Prefs.get(this.context)
    private val calendar = CalendarSource(this.context)
    private val feeds = FeedStore.get(this.context)
    private val manual = ManualStore.get(this.context)
    private val resolver = PlaceResolver(this.context)
    private val geofences = GeofenceManager(this.context)
    private val location = LocationHelper(this.context)

    suspend fun sync(now: Long = System.currentTimeMillis()) = mutex.withLock {
        val settings = prefs.current
        // Linkes iCal-naptárak (pl. Neptun) frissítése, legfeljebb 6 óránként.
        runCatching { feeds.refresh(force = false, now = now) }
        // A félév eddigi óráit követés nélkül is betöltjük (visszamenőleg), a jövőbelieket csak követéskor.
        if (Permissions.hasCalendar(context) || feeds.current.isNotEmpty() || manual.subjects.value.isNotEmpty()) {
            importEvents(settings, now)
        }
        evaluateDue(now)
        if (settings.trackingEnabled) {
            scheduleChecks(now)
            updateGeofences(now)
        }
        db.placeEvents().deleteOlderThan(now - 30 * DAY)
    }

    private suspend fun importEvents(settings: Settings, now: Long) {
        val historyFrom = settings.historyFrom(now)
        // Ennél később véget érő órákat élőben követünk (helyméréssel); a korábbiakat visszamenőleg töltjük be.
        val liveFrom = max(settings.trackingStart, now - DAY)
        val from = minOf(historyFrom, liveFrom)
        val to = if (settings.trackingEnabled) now + 2 * DAY else now
        // A kézi órarendet kifejezetten a követéshez adtad meg, ezért a kulcsszószűrő nem vonatkozik rá.
        val events = ((calendar.events(settings.calendarIds, from, to) + feeds.events(from, to))
            .filter { settings.matches(it.title) } + manual.events(from, to))
            .filter { settings.tracksType(prefs.typeOf(it.title)) }

        val seen = HashSet<Long>()
        for (e in events) {
            // Az idősávon kívüli órákat nem mérjük: lezajlásuk után kézi jelölésre betöltjük (értesítés nélkül).
            val live = settings.trackingEnabled && e.end > liveFrom && settings.inWindow(e.begin, e.end)
            val past = !live && e.end <= now && e.begin >= historyFrom
            if (!live && !past) continue

            // A kézzel megadott helyszín felülírja a naptárét (az ismétlődő óra minden alkalmánál).
            val loc = prefs.lessonLocation(e.title, e.begin) ?: e.location
            val existing = db.sessions().find(e.eventId, e.begin)
            if (existing == null) {
                seen += db.sessions().insert(
                    Session(
                        eventId = e.eventId,
                        calendarId = e.calendarId,
                        title = e.title,
                        location = loc,
                        begin = e.begin,
                        end = e.end,
                        detection = if (live) Detection.PENDING else Detection.UNKNOWN,
                        detectionNote = if (live) null else Session.BACKFILL_NOTE,
                    )
                )
            } else {
                seen += existing.id
                val changed = existing.title != e.title || existing.location != loc ||
                    existing.end != e.end || existing.calendarId != e.calendarId
                val editable = existing.detection == Detection.PENDING ||
                    (existing.isBackfilled && existing.confirmed == null)
                if (changed && editable) {
                    db.sessions().update(
                        existing.copy(title = e.title, location = loc, end = e.end, calendarId = e.calendarId)
                    )
                }
            }
            if (live) resolver.ensure(loc, now)
        }

        // Ami még el sem kezdődött és eltűnt a naptárból (törölték, áthelyezték, kiszűrted), azt töröljük.
        if (settings.trackingEnabled) {
            db.sessions().inRange(now, to)
                .filter { it.begin > now && it.id !in seen && it.detection == Detection.PENDING }
                .forEach { db.sessions().delete(it.id) }
        }
        // A még nem jelölt, visszamenőleg betöltött órák közül is töröljük, ami már nincs a naptárban
        // (pl. eltávolított naptár, módosított szűrő vagy későbbre állított kezdődátum).
        db.sessions().unconfirmedWithNote(Session.BACKFILL_NOTE)
            .filter { it.id !in seen }
            .forEach { db.sessions().delete(it.id) }
    }

    /** Az összes még jelöletlen, visszamenőleg betöltött órát [attendance]-re állítja. */
    suspend fun confirmAllBackfilled(attendance: Attendance): Int =
        db.sessions().confirmAllWithNote(Session.BACKFILL_NOTE, attendance)

    private suspend fun scheduleChecks(now: Long) {
        val upcoming = db.sessions().inRange(now, now + SCHEDULE_AHEAD)
            .filter { it.detection == Detection.PENDING }
        for (s in upcoming) {
            Evaluator.checkpoints(s.begin, s.end).forEachIndexed { i, t ->
                if (t > now) Scheduler.scheduleCheck(context, s.id, "${s.begin}-$i", t - now)
            }
            // Ha az óra már tart, de még nincs mérés (pl. most importáltuk), mérjünk azonnal.
            if (s.begin + 5 * MINUTE <= now && db.samples().countForSession(s.id) == 0) {
                Scheduler.scheduleCheck(context, s.id, "${s.begin}-catchup", 0)
            }
            Scheduler.scheduleEvaluation(context, s.id, s.end, s.end + EVALUATION_DELAY - now)
        }
    }

    private suspend fun updateGeofences(now: Long) {
        val places = db.sessions().inRange(now, now + DAY)
            .filter { it.detection == Detection.PENDING }
            .mapNotNull { resolver.placeFor(it) }
        geofences.sync(places, now)
    }

    /** Egy időzített mérés egy óra alatt. */
    suspend fun check(sessionId: Long, now: Long = System.currentTimeMillis()) {
        val s = db.sessions().get(sessionId) ?: return
        if (s.detection != Detection.PENDING) return
        if (now < s.begin - 2 * MINUTE || now > s.end + 5 * MINUTE) return
        val place = resolver.placeFor(s) ?: return
        val loc = location.current() ?: return
        val distance = LocationHelper.distance(loc.latitude, loc.longitude, place.lat!!, place.lng!!)
        db.samples().insert(
            LocationSample(
                sessionId = s.id,
                time = now,
                distance = distance,
                accuracy = if (loc.hasAccuracy()) loc.accuracy else Evaluator.MAX_ACCURACY,
            )
        )
    }

    private suspend fun evaluateDue(now: Long) {
        for (s in db.sessions().dueForEvaluation(now)) {
            val place = resolver.placeFor(s)
            val samples = db.samples().forSession(s.id)
            val events = place?.let {
                db.placeEvents().between(it.id, s.begin - Evaluator.GEOFENCE_LOOKBACK, s.end)
            }.orEmpty()
            val verdict = Evaluator.evaluate(place?.radius, s.begin, s.end, samples, events)
            db.sessions().setDetection(s.id, verdict.detection, verdict.note)

            val evaluated = s.copy(detection = verdict.detection, detectionNote = verdict.note)
            if (verdict.detection != Detection.PRESENT || prefs.current.notifyPresent) {
                Notifications.askConfirmation(context, evaluated)
            }
        }
    }

    suspend fun confirm(sessionId: Long, attendance: Attendance?) {
        db.sessions().confirm(sessionId, attendance)
        Notifications.cancel(context, sessionId)
    }

    /**
     * Kézi helyszín az órához: a tárgy minden ugyanilyen (azonos napon, azonos időben kezdődő) órájára
     * érvényes, a már betöltöttekre és a későbbiekre is. Üres [location]: vissza a naptár szerintire
     * (a még nem kiértékelt órák a következő szinkronnál kapják vissza).
     */
    suspend fun setLessonLocation(session: Session, location: String) = mutex.withLock {
        val loc = location.trim()
        prefs.setLessonLocation(session.title, session.begin, loc)
        if (loc.isEmpty()) return@withLock
        val key = Prefs.lessonKey(session.title, session.begin)
        db.sessions().withTitle(session.title)
            .filter { it.location != loc && Prefs.lessonKey(it.title, it.begin) == key }
            .forEach { db.sessions().update(it.copy(location = loc)) }
        resolver.ensure(loc)
        geofences.invalidate()
    }

    suspend fun acceptAll() {
        db.sessions().acceptAllDetections()
        Notifications.cancelAll(context)
    }

    /** Kikapcsoláskor a még el nem kezdődött órákat eldobjuk. */
    suspend fun onTrackingDisabled(now: Long = System.currentTimeMillis()) = mutex.withLock {
        db.sessions().inRange(now, Long.MAX_VALUE)
            .filter { it.begin > now && it.detection == Detection.PENDING }
            .forEach { db.sessions().delete(it.id) }
        geofences.sync(emptyList(), now)
    }

    /** A helyszín koordinátáit a jelenlegi pozícióra állítja. Siker esetén a pontosságot adja vissza. */
    suspend fun setPlaceToCurrentLocation(placeId: Long): Float? {
        val place = db.places().byId(placeId) ?: return null
        val loc = location.current() ?: return null
        db.places().update(
            place.copy(
                lat = loc.latitude,
                lng = loc.longitude,
                address = null,
                source = PlaceSource.MANUAL,
            )
        )
        geofences.invalidate()
        return loc.accuracy
    }

    suspend fun ensureDefaultPlace(): Place {
        db.places().byKey(Place.DEFAULT_KEY)?.let { return it }
        db.places().insert(Place(key = Place.DEFAULT_KEY, label = "Alapértelmezett helyszín"))
        return db.places().byKey(Place.DEFAULT_KEY)!!
    }

    companion object {
        private val mutex = Mutex()
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * MINUTE
        private const val SCHEDULE_AHEAD = 8 * 60 * MINUTE
        private const val EVALUATION_DELAY = 3 * MINUTE
    }
}
