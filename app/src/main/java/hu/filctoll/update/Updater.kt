package hu.filctoll.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ReleaseInfo(
    val tag: String,
    val version: String,
    val title: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val size: Long,
    /** Hex SHA-256, ha a GitHub megadja. */
    val sha256: String?,
)

class UpdateException(message: String) : IOException(message)

/**
 * Frissítés a nyilvános GitHub-repó Releases oldaláról. Bejelentkezés és token nem kell:
 * a kiadások adatait és az APK-t bárki letöltheti.
 */
class Updater(context: Context) {
    private val context = context.applicationContext
    private val updatesDir = File(this.context.cacheDir, "updates")

    init {
        // A korábbi (privát repós) verziók itt tárolták a GitHub-tokent; már nincs rá szükség.
        File(this.context.noBackupFilesDir, "github_token").delete()
    }

    val currentVersion: String
        get() = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"

    /** A legfrissebb kiadás adatai. Hálózati hívás – háttérszálon hívandó. */
    fun latestRelease(): ReleaseInfo {
        val conn = openFollowing("$API/repos/$OWNER/$REPO/releases/latest", "application/vnd.github+json")
        try {
            when (val code = conn.responseCode) {
                200 -> Unit
                404 -> throw UpdateException("Még nincs elérhető kiadás.")
                403, 429 -> throw UpdateException("A GitHub átmenetileg korlátozza a lekérdezéseket – próbáld újra később.")
                else -> throw UpdateException("GitHub-hiba: HTTP $code")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                ?: throw UpdateException("A legfrissebb kiadásban nincs APK.")
            val tag = json.getString("tag_name")
            return ReleaseInfo(
                tag = tag,
                version = tag.removePrefix("v").removePrefix("V"),
                title = json.optString("name").ifBlank { tag },
                notes = json.optString("body"),
                assetName = apk.getString("name"),
                downloadUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size"),
                sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Letölti az APK-t. [onProgress] 0..1 közötti értéket kap. */
    fun download(release: ReleaseInfo, onProgress: (Float) -> Unit): File {
        updatesDir.mkdirs()
        updatesDir.listFiles()?.forEach { it.delete() }
        val target = File(updatesDir, release.assetName.replace(Regex("[^A-Za-z0-9._-]"), "_"))

        val conn = openFollowing(release.downloadUrl, "application/octet-stream")
        try {
            if (conn.responseCode != 200) throw UpdateException("Letöltési hiba: HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.size
            val digest = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256 != null && hex != release.sha256) {
                target.delete()
                throw UpdateException("A letöltött fájl sérült (ellenőrzőösszeg-eltérés).")
            }
            return target
        } finally {
            conn.disconnect()
        }
    }

    /** Engedélyezve van-e, hogy az app APK-t telepítsen. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Elindítja a rendszer telepítőjét; a felhasználónak jóvá kell hagynia. */
    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * Kérés az átirányításokat követve (pl. a letöltés tárhelyére), de csak https-címekre.
     */
    private fun openFollowing(url: String, accept: String): HttpURLConnection {
        var conn = open(url, accept)
        var redirects = 0
        while (conn.responseCode in REDIRECT_CODES) {
            val location = conn.getHeaderField("Location") ?: break
            val next = URL(conn.url, location)
            conn.disconnect()
            if (++redirects > 5) throw UpdateException("Túl sok átirányítás.")
            if (next.protocol != "https") throw UpdateException("Nem biztonságos átirányítás: ${next.host}")
            conn = open(next.toString(), accept)
        }
        return conn
    }

    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "Filctoll-updater")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }

    companion object {
        const val OWNER = "Akos0717"
        const val REPO = "Filctoll"
        const val RELEASES_URL = "https://github.com/$OWNER/$REPO/releases"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val API = "https://api.github.com"

        /** Igaz, ha [candidate] (pl. "1.2") újabb, mint [current] (pl. "1.1"). */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.trim().removePrefix("v").split('.', '-', '+')
                .map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
