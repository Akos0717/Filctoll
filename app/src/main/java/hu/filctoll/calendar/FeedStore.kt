package hu.filctoll.calendar

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Linkről vagy fájlból hozzáadott iCal-naptár (pl. Neptun-export). */
data class IcsFeed(
    val id: Long,
    val name: String,
    /** null, ha fájlból importáltuk (akkor nem frissül magától). */
    val url: String?,
    val lastFetched: Long = 0,
    val lastError: String? = null,
)

class FeedException(message: String) : IOException(message)

/**
 * Az iCal-naptárak listája és tartalma. A lista a beállításokban, a letöltött .ics az app saját
 * tárhelyén van, így a telefon naptár-adatbázisától (és a Google-szinkrontól) függetlenül működik.
 */
class FeedStore private constructor(context: Context) {
    private val context = context.applicationContext
    private val sp = this.context.getSharedPreferences("feeds", Context.MODE_PRIVATE)
    private val dir = File(this.context.filesDir, "feeds").apply { mkdirs() }

    private val _feeds = MutableStateFlow(read())
    val feeds: StateFlow<List<IcsFeed>> = _feeds.asStateFlow()
    val current: List<IcsFeed> get() = _feeds.value

    /** Link hozzáadása (https://, http:// vagy webcal://). Hálózati hívás – háttérszálon. */
    fun addUrl(input: String): IcsFeed {
        val url = normalizeUrl(input)
        current.firstOrNull { it.url == url }?.let { throw FeedException("Ez a naptár már hozzá van adva.") }
        val text = download(url)
        val cal = parseOrThrow(text)
        val name = cal.name ?: runCatching { URL(url).host }.getOrNull() ?: "Naptár"
        return save(IcsFeed(id = nextId(), name = name, url = url, lastFetched = System.currentTimeMillis()), text)
    }

    /** .ics fájl importálása (pl. a Neptunból letöltött fájl). */
    fun addFile(uri: Uri, displayName: String?): IcsFeed {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytesCompat(MAX_SIZE + 1)
            if (bytes.size > MAX_SIZE) throw FeedException("A fájl túl nagy.")
            String(bytes, Charsets.UTF_8)
        } ?: throw FeedException("A fájl nem olvasható.")
        val cal = parseOrThrow(text)
        val name = cal.name ?: displayName?.substringBeforeLast('.')?.ifBlank { null } ?: "Importált naptár"
        return save(IcsFeed(id = nextId(), name = name, url = null, lastFetched = System.currentTimeMillis()), text)
    }

    fun remove(id: Long) {
        File(dir, "$id.ics").delete()
        write(current.filterNot { it.id == id })
    }

    /** A linkes naptárak frissítése, ha [force] vagy régebbi, mint [REFRESH_INTERVAL]. Hálózati hívás. */
    fun refresh(force: Boolean, now: Long = System.currentTimeMillis()): List<String> {
        val errors = mutableListOf<String>()
        for (feed in current) {
            val url = feed.url ?: continue
            if (!force && now - feed.lastFetched < REFRESH_INTERVAL) continue
            try {
                val text = download(url)
                parseOrThrow(text)
                File(dir, "${feed.id}.ics").writeText(text)
                update(feed.id) { it.copy(lastFetched = now, lastError = null) }
            } catch (e: Exception) {
                val msg = (e as? FeedException)?.message ?: "Nem sikerült letölteni"
                errors += "${feed.name}: $msg"
                // Hiba esetén a korábban letöltött tartalom marad érvényben.
                update(feed.id) { it.copy(lastFetched = now, lastError = msg) }
            }
        }
        return errors
    }

    /** Az összes iCal-naptár eseménye a megadott időszakban, a [CalendarSource]-szal azonos formában. */
    fun events(from: Long, to: Long): List<CalendarEvent> =
        current.flatMap { feed -> eventsOf(feed, from, to) }

    fun eventsOf(feed: IcsFeed, from: Long, to: Long): List<CalendarEvent> {
        val file = File(dir, "${feed.id}.ics")
        if (!file.exists()) return emptyList()
        val cal = runCatching { IcsParser.parse(file.readText(), from, to) }.getOrNull() ?: return emptyList()
        return cal.events.mapNotNull { e ->
            if (Neptun.isDeadline(e.title)) return@mapNotNull null
            CalendarEvent(
                eventId = eventIdFor(feed.id, e.uid),
                calendarId = calendarIdFor(feed.id),
                title = Neptun.cleanTitle(e.title).ifEmpty { "(névtelen esemény)" },
                location = e.location,
                begin = e.begin,
                end = e.end,
            )
        }
    }

    private fun parseOrThrow(text: String): IcsCalendar {
        if (!IcsParser.looksLikeIcs(text)) {
            throw FeedException("Ez nem naptárfájl (iCal). Ellenőrizd a linket – lehet, hogy lejárt vagy bejelentkezés kell hozzá.")
        }
        return IcsParser.parse(text)
    }

    private fun download(url: String): String {
        var target = URL(url)
        var redirects = 0
        while (true) {
            val conn = (target.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "text/calendar, */*")
                setRequestProperty("User-Agent", "Filctoll")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: throw FeedException("Hibás átirányítás.")
                    if (++redirects > 5) throw FeedException("Túl sok átirányítás.")
                    target = URL(target, location)
                    continue
                }
                if (code == 401 || code == 403) throw FeedException("A link nem érhető el (HTTP $code) – lehet, hogy lejárt.")
                if (code == 404) throw FeedException("A link nem található (HTTP 404).")
                if (code != 200) throw FeedException("Letöltési hiba: HTTP $code")
                val bytes = conn.inputStream.use { it.readNBytesCompat(MAX_SIZE + 1) }
                if (bytes.size > MAX_SIZE) throw FeedException("A naptár túl nagy.")
                return String(bytes, Charsets.UTF_8)
            } catch (e: FeedException) {
                throw e
            } catch (e: IOException) {
                throw FeedException("Nincs internetkapcsolat, vagy a szerver nem válaszol.")
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun save(feed: IcsFeed, text: String): IcsFeed {
        File(dir, "${feed.id}.ics").writeText(text)
        write(current + feed)
        return feed
    }

    private fun update(id: Long, block: (IcsFeed) -> IcsFeed) {
        write(current.map { if (it.id == id) block(it) else it })
    }

    private fun nextId(): Long = (current.maxOfOrNull { it.id } ?: 0) + 1

    @Synchronized
    private fun write(list: List<IcsFeed>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                f.url?.let { put("url", it) }
                put("lastFetched", f.lastFetched)
                f.lastError?.let { put("lastError", it) }
            })
        }
        sp.edit { putString(K_FEEDS, arr.toString()) }
        _feeds.value = list
    }

    private fun read(): List<IcsFeed> = runCatching {
        val arr = JSONArray(sp.getString(K_FEEDS, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            IcsFeed(
                id = o.getLong("id"),
                name = o.getString("name"),
                url = o.optString("url").ifEmpty { null },
                lastFetched = o.optLong("lastFetched"),
                lastError = o.optString("lastError").ifEmpty { null },
            )
        }
    }.getOrDefault(emptyList())

    companion object {
        private const val K_FEEDS = "feeds"
        private const val MAX_SIZE = 10 * 1024 * 1024
        const val REFRESH_INTERVAL = 6 * 60 * 60_000L

        // Csak az applicationContext-et tartja, ezért nem szivárog.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: FeedStore? = null

        fun get(context: Context): FeedStore =
            instance ?: synchronized(this) {
                instance ?: FeedStore(context).also { instance = it }
            }

        fun normalizeUrl(input: String): String {
            val s = input.trim()
            val url = when {
                s.startsWith("webcal://", true) -> "https://" + s.substring(9)
                s.startsWith("webcals://", true) -> "https://" + s.substring(10)
                s.startsWith("https://", true) || s.startsWith("http://", true) -> s
                else -> throw FeedException("A link https:// vagy webcal:// kezdetű legyen.")
            }
            runCatching { URL(url) }.getOrNull() ?: throw FeedException("Érvénytelen link.")
            return url
        }

        /** Negatív azonosító, hogy ne ütközzön a telefon naptárainak azonosítóival. */
        fun calendarIdFor(feedId: Long): Long = -feedId

        fun isFeedCalendar(calendarId: Long): Boolean = calendarId < 0

        /** Stabil, negatív esemény-azonosító (FNV-1a 64) a naptár és az esemény UID-ja alapján. */
        fun eventIdFor(feedId: Long, uid: String): Long {
            var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (b in "$feedId:$uid".toByteArray(Charsets.UTF_8)) {
                h = h xor (b.toLong() and 0xff)
                h *= 0x100000001b3L
            }
            return h or Long.MIN_VALUE
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var total = 0
    while (total < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}
