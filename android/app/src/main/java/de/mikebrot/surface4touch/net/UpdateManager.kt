package de.mikebrot.surface4touch.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import de.mikebrot.surface4touch.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object UpdateManager {

    private const val LATEST_API_URL = "https://api.github.com/repos/MikeBrot/surface-4-touch/releases/latest"
    private const val RELEASES_WEB_URL = "https://github.com/MikeBrot/surface-4-touch/releases"

    suspend fun checkLatestRelease(currentVersion: String): AppUpdateInfo = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(LATEST_API_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Surface4Touch-Android/$currentVersion")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext AppUpdateInfo(
                    releaseUrl = RELEASES_WEB_URL,
                    message = "GitHub-Abfrage fehlgeschlagen (HTTP $code)"
                )
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val j = JSONObject(body)
            val tag = j.optString("tag_name", "").trim()
            val cleanLatest = tag.removePrefix("v").removePrefix("V")
            val htmlUrl = j.optString("html_url", RELEASES_WEB_URL).ifBlank { RELEASES_WEB_URL }

            var apkUrl = ""
            val assets = j.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url", "")
                        break
                    }
                }
            }

            val newer = isNewerVersion(cleanLatest, currentVersion)
            AppUpdateInfo(
                latestVersion = cleanLatest,
                apkUrl = apkUrl,
                releaseUrl = htmlUrl,
                hasUpdate = newer,
                message = if (newer) {
                    "Neue Version v$cleanLatest verfügbar!"
                } else {
                    "Du nutzt bereits die aktuellste Version (v$currentVersion)"
                }
            )
        } catch (e: Exception) {
            AppUpdateInfo(
                releaseUrl = RELEASES_WEB_URL,
                message = "Update-Prüfung fehlgeschlagen: ${e.message ?: "Netzwerkfehler"}"
            )
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        version: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { old ->
                if (old.name.endsWith(".apk")) old.delete()
            }
            val outFile = File(dir, "Surface4Touch-v${version.ifBlank { "latest" }}.apk")

            var currentUrl = apkUrl
            var redirects = 0
            var conn: HttpURLConnection
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Surface4Touch-Android")
                }
                val code = conn.responseCode
                if (code in 301..308 && redirects < 5) {
                    val next = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    currentUrl = next
                    redirects++
                } else {
                    break
                }
            }
            if (conn.responseCode !in 200..299) {
                val c = conn.responseCode
                conn.disconnect()
                error("Download fehlgeschlagen (HTTP $c)")
            }
            conn.inputStream.use { ins ->
                FileOutputStream(outFile).use { outs ->
                    ins.copyTo(outs)
                }
            }
            conn.disconnect()

            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }
    }

    fun isNewerVersion(latest: String, current: String): Boolean {
        val lParts = latest.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val cParts = current.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}
