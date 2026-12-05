package hu.filctoll.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import hu.filctoll.calendar.CalendarInfo
import hu.filctoll.calendar.CalendarSource
import hu.filctoll.calendar.FeedException
import hu.filctoll.calendar.FeedStore
import hu.filctoll.calendar.IcsFeed
import hu.filctoll.data.AppDatabase
import hu.filctoll.data.Attendance
import hu.filctoll.data.Backup
import hu.filctoll.data.BackupData
import hu.filctoll.data.BackupException
import hu.filctoll.data.CourseType
import hu.filctoll.data.ExamResult
import hu.filctoll.data.ManualStore
import hu.filctoll.data.ManualSubject
import hu.filctoll.data.Place
import hu.filctoll.data.Prefs
import hu.filctoll.data.Session
import hu.filctoll.data.Settings
import hu.filctoll.data.SubjectLimit
import hu.filctoll.location.GeofenceManager
import hu.filctoll.sync.PcViewServer
import hu.filctoll.tracking.Scheduler
import hu.filctoll.tracking.Tracker
import hu.filctoll.update.ReleaseInfo
import hu.filctoll.update.UpdateException
import hu.filctoll.update.Updater
import hu.filctoll.util.Format
import hu.filctoll.util.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PermissionState(
    val calendar: Boolean = false,
    val location: Boolean = false,
    val fineLocation: Boolean = false,
    val backgroundLocation: Boolean = false,
    val notifications: Boolean = false,
    val batteryUnrestricted: Boolean = false,
) {
    val essentialsGranted: Boolean get() = calendar && location && backgroundLocation
}

data class SubjectStats(
    val title: String,
    val type: CourseType,
    /** Kézzel állították-e be a típust. */
    val typeOverridden: Boolean,
    val present: Int,
    val absent: Int,
    val excused: Int,
    val undecided: Int,
    val unconfirmed: Int,
    val limit: Int?,
    /** A még hátralévő (le nem zajlott) órák száma a félévből. */
    val upcoming: Int = 0,
) {
    val total: Int get() = present + absent + excused + undecided

    /** Hányszor hiányozhat még; null, ha nincs megadva korlát. Negatív: túllépve. */
    val remaining: Int? get() = limit?.let { it - absent }

    /**
     * Megvan-e az elegendő jelenlét: akkor is belefér a korlátba, ha az összes hátralévő
     * órát kihagyod (vagyis már egyikre sem kell bemenni).
     */
    val secured: Boolean get() = remaining?.let { it >= 0 && upcoming <= it } ?: false
}

data class UpdateState(
    val currentVersion: String,
    val checking: Boolean = false,
    val checked: Boolean = false,
    val latest: ReleaseInfo? = null,
    /** Letöltés folyamatban (0..1), vagy null. */
    val progress: Float? = null,
    val error: String? = null,
) {
    val updateAvailable: Boolean
        get() = latest != null && Updater.isNewer(latest.version, currentVersion)
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()
    private val db = AppDatabase.get(app)
    private val prefs = Prefs.get(app)
    private val tracker = Tracker(app)
    private val calendarSource = CalendarSource(app)

    val settings: StateFlow<Settings> = prefs.settings

    /** Az órák; „Csak gyakorlat és labor” módban a többi típus (pl. a korábban jelölt előadások) rejtve. */
    val sessions: StateFlow<List<Session>> =
        combine(db.sessions().observeAll(), prefs.settings, prefs.courseTypes) { list, s, types ->
            if (!s.onlyPracticeLab) list
            else list.filter { s.tracksType(types[it.title] ?: CourseType.detect(it.title)) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val places: StateFlow<List<Place>> = db.places().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val limits: StateFlow<Map<String, Int>> = db.limits().observeAll()
        .map { list -> list.associate { it.title to it.maxAbsences } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Percenként frissülő "most", hogy a "folyamatban / hamarosan" címkék frissüljenek. */
    val now: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), System.currentTimeMillis())

    private val _calendars = MutableStateFlow<List<CalendarInfo>>(emptyList())
    val calendars: StateFlow<List<CalendarInfo>> = _calendars.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionState())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    private val updater = Updater(app)
    private val _update = MutableStateFlow(UpdateState(currentVersion = updater.currentVersion))
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    private val pcView = PcViewServer.get(app)
    val pcViewState: StateFlow<PcViewServer.State> = pcView.state

    /** PC-s nézet: a telefon kiszolgálja az adatokat a helyi Wi-Fi-n, a PC böngészőből nézi és módosítja. */
    fun setPcView(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { if (enabled) pcView.start() else pcView.stop() }
    }

    fun approvePcDevice(token: String) = pcView.approve(token)

    fun rejectPcDevice(token: String) = pcView.reject(token)

    fun forgetPcDevices() {
        pcView.forgetDevices()
        _messages.tryEmit("A PC-ket elfelejtettük – legközelebb újra jóvá kell hagyni őket")
    }

    fun onResume() {
        refreshPermissions()
        loadCalendars()
        syncNow(quiet = true)
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheck > AUTO_UPDATE_CHECK_INTERVAL) {
            checkForUpdate(quiet = true)
        }
    }

    fun checkForUpdate(quiet: Boolean = false) {
        if (_update.value.checking || _update.value.progress != null) return
        viewModelScope.launch {
            _update.value = _update.value.copy(checking = true, error = null)
            try {
                val latest = withContext(Dispatchers.IO) { updater.latestRelease() }
                prefs.lastUpdateCheck = System.currentTimeMillis()
                val newer = Updater.isNewer(latest.version, _update.value.currentVersion)
                _update.value = _update.value.copy(latest = latest, checked = true)
                when {
                    newer -> _messages.tryEmit("Új verzió érhető el: ${latest.version} – Beállítások → Frissítések")
                    !quiet -> _messages.tryEmit("A legfrissebb verziót használod")
                }
            } catch (e: Exception) {
                val msg = if (e is UpdateException) e.message else "Nem sikerült elérni a GitHubot"
                _update.value = _update.value.copy(error = msg)
                if (!quiet) _messages.tryEmit(msg ?: "Hiba a frissítés keresésekor")
            } finally {
                _update.value = _update.value.copy(checking = false)
            }
        }
    }

    fun downloadAndInstall() {
        val release = _update.value.latest ?: return
        if (_update.value.progress != null) return
        if (!updater.canInstall()) {
            _messages.tryEmit("Engedélyezd az alkalmazások telepítését ennek az appnak, majd próbáld újra")
            updater.openInstallPermissionSettings()
            return
        }
        viewModelScope.launch {
            _update.value = _update.value.copy(progress = 0f, error = null)
            try {
                val apk = withContext(Dispatchers.IO) {
                    updater.download(release) { p -> _update.value = _update.value.copy(progress = p) }
                }
                updater.install(apk)
            } catch (e: Exception) {
                val msg = if (e is UpdateException) e.message else "A letöltés nem sikerült"
                _update.value = _update.value.copy(error = msg)
                _messages.tryEmit(msg ?: "A letöltés nem sikerült")
            } finally {
                _update.value = _update.value.copy(progress = null)
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = PermissionState(
            calendar = Permissions.hasCalendar(context),
            location = Permissions.hasAnyLocation(context),
            fineLocation = Permissions.hasFineLocation(context),
            backgroundLocation = Permissions.hasBackgroundLocation(context),
            notifications = Permissions.hasNotifications(context),
            batteryUnrestricted = Permissions.ignoresBatteryOptimizations(context),
        )
    }

    private val feedStore = FeedStore.get(app)
    val feeds: StateFlow<List<IcsFeed>> = feedStore.feeds

    /** iCal-naptáranként az órák száma a következő 14 napban. */
    private val _feedCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val feedCounts: StateFlow<Map<Long, Int>> = _feedCounts.asStateFlow()

    private val _feedBusy = MutableStateFlow(false)
    val feedBusy: StateFlow<Boolean> = _feedBusy.asStateFlow()

    fun loadCalendars() {
        viewModelScope.launch {
            _calendars.value = withContext(Dispatchers.IO) { calendarSource.calendars() }
        }
        loadFeedCounts()
    }

    private fun loadFeedCounts() {
        viewModelScope.launch {
            _feedCounts.value = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                feedStore.current.associate { f ->
                    f.id to feedStore.eventsOf(f, now, now + CalendarInfo.UPCOMING_DAYS * 24 * 60 * 60_000L).size
                }
            }
        }
    }

    /** iCal-link hozzáadása (pl. Neptun naptár-export). */
    fun addFeedUrl(url: String, onSuccess: () -> Unit = {}) = feedAction {
        val feed = feedStore.addUrl(url)
        withContext(Dispatchers.Main) { onSuccess() }
        "„${feed.name}” hozzáadva"
    }

    /** .ics fájl importálása. */
    fun addFeedFile(uri: Uri) = feedAction {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        val feed = feedStore.addFile(uri, name)
        "„${feed.name}” importálva"
    }

    fun refreshFeeds() = feedAction {
        val errors = feedStore.refresh(force = true)
        if (errors.isEmpty()) "Naptárak frissítve" else errors.joinToString("\n")
    }

    fun removeFeed(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            feedStore.remove(id)
            loadFeedCounts()
            syncNow(quiet = true)
        }
    }

    /** Megnyitott .ics fájl vagy webcal-link (pl. a böngészőből „Megnyitás ezzel”). */
    fun handleIncoming(uri: Uri) {
        when (uri.scheme?.lowercase()) {
            "webcal", "webcals", "http", "https" -> addFeedUrl(uri.toString())
            "content", "file" -> addFeedFile(uri)
        }
    }

    private fun feedAction(block: suspend () -> String) {
        if (_feedBusy.value) return
        viewModelScope.launch {
            _feedBusy.value = true
            try {
                val msg = withContext(Dispatchers.IO) { block() }
                _messages.tryEmit(msg)
                loadFeedCounts()
                syncNow(quiet = true)
            } catch (e: Exception) {
                _messages.tryEmit((e as? FeedException)?.message ?: "Hiba: ${e.message}")
            } finally {
                _feedBusy.value = false
            }
        }
    }

    /** Bekapcsolja egy (pl. Neptunról feliratkozott) naptár letöltését a telefonra. */
    fun enableCalendarSync(calendar: CalendarInfo) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { calendarSource.enableSync(calendar) }
            if (ok) {
                if (calendar.id !in prefs.current.calendarIds) {
                    prefs.update { it.copy(calendarIds = it.calendarIds + calendar.id) }
                }
                _messages.tryEmit("Szinkronizálás bekapcsolva – az események pár perc alatt megjelennek")
                loadCalendars()
                // A Google-szinkron eltarthat egy ideig: nézzünk rá újra.
                repeat(6) {
                    delay(10_000)
                    loadCalendars()
                    syncNow(quiet = true)
                }
            } else {
                _messages.tryEmit("Nem sikerült bekapcsolni. Kapcsold be a Google Naptár appban: Beállítások → ${calendar.name} → Szinkronizálás")
            }
        }
    }

    fun syncNow(quiet: Boolean = false) {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            try {
                withContext(Dispatchers.IO) { tracker.sync() }
                if (!quiet) _messages.tryEmit("Szinkronizálva")
            } catch (e: Exception) {
                _messages.tryEmit("Hiba a szinkronizáláskor: ${e.message}")
            } finally {
                _syncing.value = false
            }
        }
    }

    fun confirm(sessionId: Long, attendance: Attendance?) {
        viewModelScope.launch { tracker.confirm(sessionId, attendance) }
    }

    /** Az óra-dialógus mentése: állapot, és ha módosult, a helyszín. */
    fun saveSession(session: Session, attendance: Attendance?, location: String?) {
        confirm(session.id, attendance)
        if (location != null) setLessonLocation(session, location)
    }

    /** Kézi helyszín az óra minden ismétlődéséhez (üres: vissza a naptár szerintire). */
    fun setLessonLocation(session: Session, location: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { tracker.setLessonLocation(session, location) }
            _messages.tryEmit(
                if (location.isBlank()) "Helyszín visszaállítva a naptár szerintire"
                else "Helyszín mentve – a tárgy minden ilyen órájára érvényes"
            )
            syncNow(quiet = true)
        }
    }

    fun acceptAll() {
        viewModelScope.launch {
            tracker.acceptAll()
            _messages.tryEmit("Az automatikus felismerések elfogadva")
        }
    }

    fun setTracking(enabled: Boolean) {
        val now = System.currentTimeMillis()
        prefs.update {
            if (enabled && !it.trackingEnabled) it.copy(trackingEnabled = true, trackingStart = now)
            else it.copy(trackingEnabled = enabled)
        }
        // Kikapcsolva a 15 percenkénti háttérfeladat is leáll.
        Scheduler.schedulePeriodic(context)
        if (enabled) {
            syncNow(quiet = true)
        } else {
            viewModelScope.launch(Dispatchers.IO) { tracker.onTrackingDisabled() }
        }
    }

    fun toggleCalendar(id: Long) {
        prefs.update {
            val ids = if (id in it.calendarIds) it.calendarIds - id else it.calendarIds + id
            it.copy(calendarIds = ids)
        }
        syncNow(quiet = true)
    }

    fun setKeywordFilter(text: String) {
        prefs.update { it.copy(keywordFilter = text.trim()) }
        syncNow(quiet = true)
        _messages.tryEmit("Szűrő mentve")
    }

    fun setNotifyPresent(value: Boolean) {
        prefs.update { it.copy(notifyPresent = value) }
    }

    /** Követési idősáv: [from]/[to] perc éjféltől, [days] 1 = hétfő … 7 = vasárnap. */
    fun setTrackingWindow(enabled: Boolean, from: Int, to: Int, days: Set<Int>) {
        if (enabled && from >= to) {
            _messages.tryEmit("A kezdés legyen korábban, mint a vége")
            return
        }
        prefs.update { it.copy(windowEnabled = enabled, windowFrom = from, windowTo = to, windowDays = days) }
        // A már beütemezett, de most az idősávon kívül eső órák mérését elengedjük (és fordítva).
        syncNow(quiet = true)
    }

    fun setOnlyPracticeLab(value: Boolean) {
        prefs.update { it.copy(onlyPracticeLab = value) }
        // Az előadásokat ne kövessük tovább (bekapcsoláskor), illetve töltsük be újra (kikapcsoláskor).
        syncNow(quiet = true)
    }

    fun setStatsFrom(millis: Long) {
        prefs.update { it.copy(statsFrom = millis) }
        // A kezdődátum a visszamenőleges betöltést is meghatározza.
        syncNow(quiet = true)
    }

    // ---- Kézi tárgyak, órarend, ZH-k ----

    private val manual = ManualStore.get(app)
    val manualSubjects: StateFlow<List<ManualSubject>> = manual.subjects
    val exams: StateFlow<List<ExamResult>> = manual.exams

    /**
     * Kézi tárgy mentése (új vagy módosított) a hiányzási korláttal és a típussal együtt.
     * Átnevezéskor az órái, a korlátja, a típusa és a ZH-i is az új nevet kapják.
     */
    fun saveManualSubject(subject: ManualSubject, limit: Int?, type: CourseType, onSaved: () -> Unit = {}) {
        val name = subject.name.trim()
        if (name.isEmpty()) {
            _messages.tryEmit("Add meg a tárgy nevét")
            return
        }
        if (manual.subjects.value.any { it.name.equals(name, ignoreCase = true) && it.id != subject.id }) {
            _messages.tryEmit("Már van ilyen nevű tárgy")
            return
        }
        viewModelScope.launch {
            val old = manual.subjects.value.firstOrNull { it.id == subject.id }?.name
            withContext(Dispatchers.IO) {
                if (old != null && old != name) {
                    db.sessions().renameIn(ManualStore.CALENDAR_ID, old, name)
                    db.limits().delete(old)
                    prefs.setCourseType(old, null)
                    manual.renameExamSubject(old, name)
                }
                manual.saveSubject(subject.copy(name = name))
                if (limit == null) db.limits().delete(name) else db.limits().upsert(SubjectLimit(name, limit))
                prefs.setCourseType(name, type.takeIf { it != CourseType.detect(name) })
            }
            onSaved()
            _messages.tryEmit(if (old == null) "„$name” hozzáadva" else "„$name” mentve")
            syncNow(quiet = true)
        }
    }

    /** Kézi tárgy törlése az órarendjével, az óráival (jelölésekkel együtt) és a ZH-ivel. */
    fun deleteManualSubject(subject: ManualSubject) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                manual.deleteSubject(subject.id)
                db.sessions().deleteIn(ManualStore.CALENDAR_ID, subject.name)
                // Ha a naptárból is jön ilyen nevű óra, a korlát és a típus annak is kell.
                if (db.sessions().countWithTitle(subject.name) == 0) {
                    db.limits().delete(subject.name)
                    prefs.setCourseType(subject.name, null)
                    manual.deleteExamsOf(subject.name)
                }
            }
            _messages.tryEmit("„${subject.name}” törölve")
            syncNow(quiet = true)
        }
    }

    fun saveExam(exam: ExamResult) {
        viewModelScope.launch(Dispatchers.IO) { manual.saveExam(exam) }
    }

    fun deleteExam(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { manual.deleteExam(id) }
        _messages.tryEmit("ZH törölve")
    }

    /** Mentés (.json): minden óra a jelölésekkel, a tárgyankénti hiányzási korlátok, a kézi tárgyak és a ZH-k. */
    fun exportBackup(uri: Uri) = fileAction {
        val data = BackupData(db.sessions().all(), db.limits().all(), manual.subjects.value, manual.exams.value)
        write(uri, Backup.toJson(data, System.currentTimeMillis()))
        "Mentés kész: ${data.sessions.size} óra"
    }

    /** Táblázat (.csv) Excelhez / Google Táblázatokhoz. Csak a lezajlott órák. */
    fun exportCsv(uri: Uri) = fileAction {
        val now = System.currentTimeMillis()
        val list = db.sessions().all().filter { it.begin <= now }
        write(uri, Backup.toCsv(list))
        "Táblázat kész: ${list.size} óra"
    }

    fun importBackup(uri: Uri) = fileAction {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw BackupException("A fájl nem olvasható.")
        val data = Backup.fromJson(text)
        val r = Backup.merge(db, data, System.currentTimeMillis())
        val (subjects, exams) = manual.merge(data.manualSubjects, data.exams)
        if (subjects > 0) syncNow(quiet = true)
        "Importálva: ${r.added} új óra, ${r.updated} jelölés frissítve" +
            (if (r.limits > 0) ", ${r.limits} tárgykorlát" else "") +
            (if (subjects > 0) ", $subjects kézi tárgy" else "") +
            (if (exams > 0) ", $exams ZH" else "")
    }

    private fun write(uri: Uri, text: String) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: throw BackupException("A fájl nem írható.")
    }

    private fun fileAction(block: suspend () -> String) {
        viewModelScope.launch {
            val msg = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: BackupException) {
                e.message ?: "Hiba"
            } catch (e: Exception) {
                "Hiba: ${e.message ?: e.javaClass.simpleName}"
            }
            _messages.tryEmit(msg)
        }
    }

    /** Az összes jelöletlen, visszamenőleg betöltött óra megjelölése egyszerre. */
    fun confirmAllBackfilled(attendance: Attendance) {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { tracker.confirmAllBackfilled(attendance) }
            _messages.tryEmit("$n óra megjelölve: ${attendanceLabel(attendance).lowercase()}")
        }
    }

    val courseTypes: StateFlow<Map<String, CourseType>> = prefs.courseTypes

    /** null vagy az automatikusan felismert típus: nincs kézi felülírás. */
    fun setCourseType(title: String, type: CourseType?) {
        prefs.setCourseType(title, type?.takeIf { it != CourseType.detect(title) })
        // A típus dönti el, követjük-e az órát „Csak gyakorlat és labor” módban.
        if (prefs.current.onlyPracticeLab) syncNow(quiet = true)
    }

    fun setLimit(title: String, max: Int?) {
        viewModelScope.launch {
            if (max == null) db.limits().delete(title) else db.limits().upsert(SubjectLimit(title, max))
        }
    }

    fun setPlaceToCurrentLocation(placeId: Long?) {
        viewModelScope.launch {
            _messages.tryEmit("Helymeghatározás folyamatban…")
            val id = placeId ?: tracker.ensureDefaultPlace().id
            val accuracy = withContext(Dispatchers.IO) { tracker.setPlaceToCurrentLocation(id) }
            if (accuracy == null) {
                _messages.tryEmit("Nem sikerült meghatározni a helyzetedet")
            } else {
                _messages.tryEmit("Helyszín beállítva (±${Format.distance(accuracy)})")
                syncNow(quiet = true)
            }
        }
    }

    fun setRadius(placeId: Long, radius: Float) {
        viewModelScope.launch {
            val place = db.places().byId(placeId) ?: return@launch
            db.places().update(place.copy(radius = radius))
            GeofenceManager(context).invalidate()
            syncNow(quiet = true)
        }
    }

    fun deletePlace(placeId: Long) {
        viewModelScope.launch {
            db.places().delete(placeId)
            GeofenceManager(context).invalidate()
            syncNow(quiet = true)
        }
    }

    companion object {
        private const val AUTO_UPDATE_CHECK_INTERVAL = 12 * 60 * 60_000L

        fun subjectStats(
            sessions: List<Session>,
            limits: Map<String, Int>,
            statsFrom: Long,
            now: Long,
            types: Map<String, CourseType> = emptyMap(),
            /** Akkor is szerepeljenek, ha még nincs lezajlott órájuk (pl. kézzel felvett tárgyak). */
            extraTitles: Collection<String> = emptyList(),
        ): List<SubjectStats> {
            val upcoming = sessions
                .filter { it.begin >= statsFrom && it.end > now && it.effective != Attendance.CANCELLED }
                .groupingBy { it.title }
                .eachCount()
            val past = sessions
                .filter { it.begin >= statsFrom && it.end <= now && it.effective != Attendance.CANCELLED }
                .groupBy { it.title }
            val all = past + extraTitles.filter { it !in past }.associateWith { emptyList<Session>() }
            return all
                .map { (title, list) ->
                    SubjectStats(
                        title = title,
                        type = types[title] ?: CourseType.detect(title),
                        typeOverridden = title in types,
                        present = list.count { it.effective == Attendance.PRESENT },
                        absent = list.count { it.effective == Attendance.ABSENT },
                        excused = list.count { it.effective == Attendance.EXCUSED },
                        undecided = list.count { it.effective == null },
                        unconfirmed = list.count { it.needsConfirmation },
                        limit = limits[title],
                        upcoming = upcoming[title] ?: 0,
                    )
                }
                .sortedWith(compareByDescending<SubjectStats> { it.absent }.thenBy { it.title.lowercase() })
        }
    }
}
