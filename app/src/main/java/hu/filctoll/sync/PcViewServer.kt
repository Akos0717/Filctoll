package hu.filctoll.sync

import android.content.Context
import androidx.core.content.edit
import hu.filctoll.BuildConfig
import hu.filctoll.data.AppDatabase
import hu.filctoll.data.Attendance
import hu.filctoll.data.Backup
import hu.filctoll.data.BackupData
import hu.filctoll.data.Detection
import hu.filctoll.data.Prefs
import hu.filctoll.tracking.Tracker
import hu.filctoll.ui.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.time.LocalDate

/**
 * PC-s nézet: egy kis HTTP-szerver a telefonon, amit a PC böngészőjéből lehet megnyitni
 * ugyanazon a Wi-Fi-hálózaton. Az adatokat mutatja, és a jelenlét jelölését módosítani is lehet.
 *
 * Védelem: a cím egyszerű (csak az IP és a port), ezért minden új böngészőt egyszer jóvá kell
 * hagyni a telefonon; utána egy süti azonosítja (a jóváhagyott eszközöket megjegyezzük).
 * Csak helyi hálózati címekről fogad kérést, a módosító kérésekhez egyedi fejlécet vár
 * (így más weboldal nem küldheti be őket), és [IDLE_TIMEOUT] tétlenség után magától leáll.
 */
class PcViewServer private constructor(context: Context) {
    /** Jóváhagyásra váró böngésző. */
    data class PendingDevice(val token: String, val address: String, val since: Long)

    data class State(
        val running: Boolean = false,
        val url: String? = null,
        val error: String? = null,
        /** Az utolsó kérés ideje a PC-ről (0: még nem nyitották meg). */
        val lastAccess: Long = 0,
        val pending: List<PendingDevice> = emptyList(),
        val approvedCount: Int = 0,
    )

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sp = app.getSharedPreferences("pc_view", Context.MODE_PRIVATE)
    private val tracker = Tracker(app)
    private val _state = MutableStateFlow(State(approvedCount = approvedTokens().size))
    val state: StateFlow<State> = _state.asStateFlow()

    private var socket: ServerSocket? = null
    private var jobs: List<Job> = emptyList()

    @Volatile private var lastActivity = 0L
    /** Ebben a futásban elutasított címek: innen nem kérhetnek újra jóváhagyást. */
    private val rejectedAddresses = HashSet<String>()

    @Synchronized
    fun start() {
        if (socket != null) return
        val ip = localAddress()
        if (ip == null) {
            _state.value = State(error = "Nincs Wi-Fi-kapcsolat. Csatlakozz ugyanarra a Wi-Fi-re, mint a PC.",
                approvedCount = approvedTokens().size)
            return
        }
        // A 80-as porton a cím csak az IP lenne, de azt az Android általában nem engedi egy appnak.
        val server = listOf(80, PORT, 0).firstNotNullOfOrNull { runCatching { bind(it) }.getOrNull() }
        if (server == null) {
            _state.value = State(error = "Nem sikerült elindítani a PC-s nézetet.", approvedCount = approvedTokens().size)
            return
        }
        socket = server
        lastActivity = System.currentTimeMillis()
        rejectedAddresses.clear()
        val port = if (server.localPort == 80) "" else ":${server.localPort}"
        _state.value = State(running = true, url = "http://${ip.hostAddress}$port", approvedCount = approvedTokens().size)

        jobs = listOf(
            scope.launch { acceptLoop(server) },
            scope.launch {
                while (isActive) {
                    delay(30_000)
                    if (System.currentTimeMillis() - lastActivity > IDLE_TIMEOUT) {
                        stop(reason = "Leállt, mert ${IDLE_TIMEOUT / 60_000} percig senki nem nézte.")
                    }
                }
            },
        )
    }

    @Synchronized
    fun stop(reason: String? = null) {
        val s = socket ?: return
        socket = null
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        runCatching { s.close() }
        _state.value = State(error = reason, approvedCount = approvedTokens().size)
    }

    /** A telefonon jóváhagyott böngésző ettől kezdve láthatja és módosíthatja az adatokat. */
    @Synchronized
    fun approve(token: String) {
        sp.edit { putStringSet(K_TOKENS, approvedTokens() + token) }
        _state.value = _state.value.copy(
            pending = _state.value.pending.filter { it.token != token },
            approvedCount = approvedTokens().size,
        )
    }

    @Synchronized
    fun reject(token: String) {
        val p = _state.value.pending.firstOrNull { it.token == token } ?: return
        rejectedAddresses += p.address
        _state.value = _state.value.copy(pending = _state.value.pending - p)
    }

    /** Minden korábban jóváhagyott PC-t elfelejt: legközelebb újra jóvá kell hagyni. */
    @Synchronized
    fun forgetDevices() {
        sp.edit { remove(K_TOKENS) }
        _state.value = _state.value.copy(approvedCount = 0)
    }

    private fun approvedTokens(): Set<String> = sp.getStringSet(K_TOKENS, emptySet())!!.toSet()

    private enum class Access { APPROVED, PENDING, REJECTED }

    /** Egy böngésző (süti) jogosultsága; ismeretlen böngészőnél jóváhagyási kérést indít. */
    @Synchronized
    private fun access(token: String?, address: String): Pair<Access, String?> {
        if (token != null && token in approvedTokens()) return Access.APPROVED to null
        if (address in rejectedAddresses) return Access.REJECTED to null
        val pending = _state.value.pending
        if (token != null && pending.any { it.token == token }) return Access.PENDING to null
        // Új kérés: egy címről egyszerre csak egy várakozhat, összesen legfeljebb néhány.
        val fresh = randomToken()
        val list = (pending.filter { it.address != address } + PendingDevice(fresh, address, System.currentTimeMillis()))
            .takeLast(MAX_PENDING)
        _state.value = _state.value.copy(pending = list)
        return Access.PENDING to fresh
    }

    private fun bind(port: Int) = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(port))
    }

    private suspend fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try { server.accept() } catch (e: IOException) { break }
            scope.launch { runCatching { client.use { handle(it) } } }
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String) {
        fun cookie(name: String): String? = headers["cookie"]?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
    }

    private fun readRequest(reader: BufferedReader): Request? {
        val parts = (reader.readLine() ?: return null).split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0 && headers.size < 50) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val length = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY) ?: 0
        val buf = CharArray(length)
        var read = 0
        while (read < length) {
            val n = reader.read(buf, read, length - read)
            if (n < 0) break
            read += n
        }
        // ISO-8859-1-ként olvastuk (bájt = karakter), a törzs valójában UTF-8.
        val body = String(buf, 0, read).toByteArray(Charsets.ISO_8859_1).toString(Charsets.UTF_8)
        return Request(parts[0], parts[1].substringBefore('?'), headers, body)
    }

    private suspend fun handle(client: Socket) {
        client.soTimeout = 10_000
        val out = client.getOutputStream()
        if (!isLocal(client.inetAddress)) {
            respond(out, 403, TEXT, "Csak helyi hálózatról érhető el.".toByteArray())
            return
        }
        val req = readRequest(client.getInputStream().bufferedReader(Charsets.ISO_8859_1)) ?: return
        // Csak IP-címmel megnyitott oldalt szolgálunk ki (DNS-rebinding ellen).
        val host = req.headers["host"]?.substringBeforeLast(':').orEmpty()
        if (!ipLiteral.matches(host) && host != "localhost") {
            respond(out, 403, TEXT, "Az oldalt a telefonon látható IP-címmel nyisd meg.".toByteArray())
            return
        }
        lastActivity = System.currentTimeMillis()
        _state.value = _state.value.copy(lastAccess = lastActivity)

        // Maga az oldal nem tartalmaz adatot, bárki megnyithatja; az adatokhoz jóváhagyás kell.
        if (req.path == "/" || req.path == "/index.html") {
            if (req.method != "GET") return respond(out, 405, TEXT, ByteArray(0))
            respond(out, 200, "text/html; charset=utf-8", app.assets.open("pc/index.html").use { it.readBytes() })
            return
        }

        val (access, newToken) = access(req.cookie(COOKIE), client.inetAddress.hostAddress.orEmpty())
        val setCookie = newToken?.let {
            listOf("Set-Cookie: $COOKIE=$it; Path=/; Max-Age=${COOKIE_MAX_AGE}; HttpOnly; SameSite=Strict")
        }.orEmpty()
        when (access) {
            Access.PENDING -> return respond(out, 401, JSON, """{"state":"pending"}""".toByteArray(), extraHeaders = setCookie)
            Access.REJECTED -> return respond(out, 403, JSON, """{"state":"rejected"}""".toByteArray())
            Access.APPROVED -> Unit
        }

        val today = LocalDate.now()
        when {
            req.method == "GET" && req.path == "/data.json" ->
                respond(out, 200, JSON, dataJson().toByteArray())
            req.method == "GET" && req.path == "/mentes.json" -> {
                val db = AppDatabase.get(app)
                val text = Backup.toJson(BackupData(db.sessions().all(), db.limits().all()), System.currentTimeMillis())
                respond(out, 200, JSON, text.toByteArray(), attachment = "filctoll-$today.json")
            }
            req.method == "GET" && req.path == "/hianyzasok.csv" -> {
                val now = System.currentTimeMillis()
                val list = AppDatabase.get(app).sessions().all().filter { it.begin <= now }
                respond(out, 200, "text/csv; charset=utf-8", Backup.toCsv(list).toByteArray(), attachment = "hianyzasok-$today.csv")
            }
            req.method == "POST" && req.path == "/attendance" -> {
                // Egyedi fejléc nélkül (pl. egy másik weboldalról beküldött űrlap) nem fogadjuk el.
                if (req.headers["x-filctoll"] != "1") return respond(out, 403, TEXT, ByteArray(0))
                val (status, msg) = setAttendance(req.body)
                respond(out, status, JSON, JSONObject().put("message", msg).toString().toByteArray())
            }
            else -> respond(out, 404, TEXT, "Nincs ilyen oldal.".toByteArray())
        }
    }

    /** `{"id": 12, "status": "PRESENT" | "ABSENT" | "EXCUSED" | "CANCELLED" | null}`; null: megerősítés törlése. */
    private suspend fun setAttendance(body: String): Pair<Int, String> {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return 400 to "Hibás kérés."
        val id = json.optLong("id", -1)
        val raw = if (json.isNull("status")) null else json.optString("status")
        val attendance = raw?.let { s -> Attendance.entries.firstOrNull { it.name == s } ?: return 400 to "Ismeretlen állapot." }
        val session = AppDatabase.get(app).sessions().get(id) ?: return 404 to "Nincs ilyen óra."
        if (session.begin > System.currentTimeMillis()) return 400 to "Ez az óra még el sem kezdődött."
        tracker.confirm(id, attendance)
        return 200 to "Mentve"
    }

    /** A PC-s oldal adatai: tárgyankénti összesítés és az órák listája. */
    private suspend fun dataJson(): String {
        val db = AppDatabase.get(app)
        val prefs = Prefs.get(app)
        val now = System.currentTimeMillis()
        val settings = prefs.current
        val from = settings.historyFrom(now)
        val types = prefs.courseTypes.value
        val sessions = db.sessions().all().filter { settings.tracksType(prefs.typeOf(it.title)) }
        val limits = db.limits().all().associate { it.title to it.maxAbsences }
        val stats = MainViewModel.subjectStats(sessions, limits, from, now, types)

        val root = JSONObject()
        root.put("version", BuildConfig.VERSION_NAME)
        root.put("generatedAt", now)
        root.put("historyFrom", from)
        root.put("subjects", JSONArray().apply {
            stats.forEach { s ->
                put(JSONObject().apply {
                    put("title", s.title)
                    put("type", s.type.label)
                    put("present", s.present)
                    put("absent", s.absent)
                    put("excused", s.excused)
                    put("undecided", s.undecided)
                    put("unconfirmed", s.unconfirmed)
                    put("upcoming", s.upcoming)
                    s.limit?.let { put("limit", it) }
                    s.remaining?.let { put("remaining", it) }
                    put("secured", s.secured)
                })
            }
        })
        root.put("sessions", JSONArray().apply {
            sessions.filter { it.begin >= from }.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("type", prefs.typeOf(s.title).label)
                    put("location", s.location)
                    put("begin", s.begin)
                    put("end", s.end)
                    put("status", s.effective?.name
                        ?: if (s.detection == Detection.PENDING) "PENDING" else "UNDECIDED")
                    put("statusLabel", Backup.statusText(s))
                    put("confirmed", s.confirmed != null)
                    s.confirmed?.let { put("confirmedStatus", it.name) }
                    s.detectionNote?.let { put("note", it) }
                })
            }
        })
        return root.toString()
    }

    private fun respond(
        out: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        attachment: String? = null,
        extraHeaders: List<String> = emptyList(),
    ) {
        val reason = when (status) {
            200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
            else -> "Method Not Allowed"
        }
        val headers = buildList {
            add("HTTP/1.1 $status $reason")
            add("Content-Type: $contentType")
            add("Content-Length: ${body.size}")
            add("Cache-Control: no-store")
            add("X-Content-Type-Options: nosniff")
            add("X-Frame-Options: DENY")
            add("Connection: close")
            attachment?.let { add("Content-Disposition: attachment; filename=\"$it\"") }
            addAll(extraHeaders)
        }
        out.write((headers.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    companion object {
        const val PORT = 8765
        const val IDLE_TIMEOUT = 30 * 60_000L
        private const val TEXT = "text/plain; charset=utf-8"
        private const val JSON = "application/json; charset=utf-8"
        private const val COOKIE = "filctoll"
        private const val COOKIE_MAX_AGE = 365 * 24 * 60 * 60
        private const val K_TOKENS = "approved_tokens"
        private const val MAX_PENDING = 3
        private const val MAX_BODY = 4096
        private val ipLiteral = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        @Volatile private var instance: PcViewServer? = null

        fun get(context: Context): PcViewServer =
            instance ?: synchronized(this) { instance ?: PcViewServer(context).also { instance = it } }

        private fun randomToken(): String {
            val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }

        /** Csak magánhálózati (otthoni/kollégiumi Wi-Fi, hotspot) címekről fogadunk kérést. */
        fun isLocal(a: InetAddress): Boolean =
            a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress

        /** A telefon IPv4-címe a helyi hálózaton; a Wi-Fi (és hotspot) csatolót részesíti előnyben. */
        private fun localAddress(): InetAddress? {
            val candidates = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
                .getOrDefault(emptyList())
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { nif -> nif.inetAddresses.toList().map { nif.name to it } }
                .filter { (_, a) -> a is Inet4Address && a.isSiteLocalAddress }
            return (candidates.firstOrNull { (name, _) -> name.startsWith("wlan") }
                ?: candidates.firstOrNull { (name, _) -> name.startsWith("ap") || name.startsWith("swlan") }
                ?: candidates.firstOrNull())?.second
        }
    }
}
