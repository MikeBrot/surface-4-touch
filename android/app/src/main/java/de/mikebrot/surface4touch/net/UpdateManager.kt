package de.mikebrot.surface4touch.net

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.FileProvider
import de.mikebrot.surface4touch.model.AppUpdateInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
        activity: Activity?,
        apkUrl: String,
        version: String,
        onBeforeExit: () -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                withContext(Dispatchers.Main) {
                    context.startActivity(permIntent)
                }
                error("Bitte zuerst 'Unbekannte Apps installieren' erlauben und erneut tippen")
            }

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

            // Stage APK into Android's PackageInstaller session so our app can cleanly exit memory
            val stagedOk = installViaPackageInstallerSession(context, outFile)
            if (stagedOk) {
                try {
                    outFile.delete()
                } catch (_: Throwable) {
                }
                withContext(Dispatchers.Main) {
                    onBeforeExit()
                    delay(350)
                    activity?.finishAndRemoveTask()
                    delay(250)
                    Process.killProcess(Process.myPid())
                }
            } else {
                // Fallback: FileProvider ACTION_VIEW (finish task but keep FileProvider alive until OS reads APK)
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
                withContext(Dispatchers.Main) {
                    onBeforeExit()
                    context.startActivity(installIntent)
                    delay(350)
                    activity?.finishAndRemoveTask()
                }
            }
            Unit
        }
    }

    private suspend fun installViaPackageInstallerSession(context: Context, apkFile: File): Boolean {
        val pi = context.packageManager.packageInstaller
        var sessionId = -1
        var receiverRegistered = false
        val action = "${context.packageName}.INSTALL_SESSION_${System.currentTimeMillis()}"
        val launched = CompletableDeferred<Boolean>()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val status = intent?.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    ?: PackageInstaller.STATUS_FAILURE
                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent?.getParcelableExtra(Intent.EXTRA_INTENT)
                        }
                        if (confirmIntent != null) {
                            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            try {
                                context.startActivity(confirmIntent)
                                launched.complete(true)
                            } catch (_: Throwable) {
                                launched.complete(false)
                            }
                        } else {
                            launched.complete(false)
                        }
                    }
                    PackageInstaller.STATUS_SUCCESS -> launched.complete(true)
                    else -> launched.complete(false)
                }
            }
        }

        return try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            sessionId = pi.createSession(params)
            val session = pi.openSession(sessionId)
            try {
                apkFile.inputStream().use { ins ->
                    session.openWrite("base.apk", 0, apkFile.length()).use { outs ->
                        ins.copyTo(outs)
                        session.fsync(outs)
                    }
                }
                val filter = IntentFilter(action)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    context.registerReceiver(receiver, filter)
                }
                receiverRegistered = true

                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(action).setPackage(context.packageName),
                    flags
                )
                session.commit(pendingIntent.intentSender)
            } finally {
                session.close()
            }

            val ok = withTimeoutOrNull(8000L) { launched.await() } == true
            if (!ok && sessionId >= 0) {
                try {
                    pi.abandonSession(sessionId)
                } catch (_: Throwable) {
                }
            }
            ok
        } catch (_: Throwable) {
            if (sessionId >= 0) {
                try {
                    pi.abandonSession(sessionId)
                } catch (_: Throwable) {
                }
            }
            false
        } finally {
            if (receiverRegistered) {
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: Throwable) {
                }
            }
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
