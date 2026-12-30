package de.mikebrot.surface4touch.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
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

    /**
     * Resolves the persistent update directory: prefers Download/Surface4Touch
     * (visible in Android file managers & Files tab) and falls back to internal app filesDir/updates.
     */
    private fun resolveUpdateDir(context: Context): File {
        try {
            val publicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Surface4Touch"
            )
            if (publicDir.exists() || publicDir.mkdirs()) {
                val probe = File(publicDir, ".write_test")
                try {
                    probe.writeText("ok")
                    probe.delete()
                    return publicDir
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
        return File(context.filesDir, "updates").apply { mkdirs() }
    }

    /**
     * Downloads the release APK into persistent local storage without deleting it
     * and without forcing installation, so the user can launch it with any installer.
     */
    suspend fun downloadApkLocally(
        context: Context,
        apkUrl: String,
        version: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = resolveUpdateDir(context)
            val safeVer = version.ifBlank { "latest" }
            val outFile = File(dir, "Surface4Touch-v$safeVer.apk")
            val tmpFile = File(dir, "Surface4Touch-v$safeVer.apk.tmp")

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
                FileOutputStream(tmpFile).use { outs ->
                    ins.copyTo(outs)
                }
            }
            conn.disconnect()

            if (outFile.exists()) outFile.delete()
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }
            outFile
        }
    }

    /**
     * Opens the locally saved APK using Android's chooser sheet so the user
     * can pick any installed APK installer app freely.
     */
    fun openApkWithChooser(context: Context, apkFile: File): Result<Unit> = runCatching {
        if (!apkFile.exists()) {
            error("Gespeicherte APK nicht gefunden: ${apkFile.name}")
        }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Installer für ${apkFile.name} wählen").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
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
