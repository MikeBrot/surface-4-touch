package de.mikebrot.surface4touch

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import de.mikebrot.surface4touch.model.AppUpdateInfo
import de.mikebrot.surface4touch.model.AuthPromptInfo
import de.mikebrot.surface4touch.model.ConnectionConfig
import de.mikebrot.surface4touch.model.DiagData
import de.mikebrot.surface4touch.model.DiscoveredHost
import de.mikebrot.surface4touch.model.FileClipboard
import de.mikebrot.surface4touch.model.FileClipboardMode
import de.mikebrot.surface4touch.model.LiveStreamSettings
import de.mikebrot.surface4touch.model.MonitorStatus
import de.mikebrot.surface4touch.model.OmarchyMenuResult
import de.mikebrot.surface4touch.model.RemoteFileEntry
import de.mikebrot.surface4touch.model.RemoteFilesResult
import de.mikebrot.surface4touch.model.ScreenDimensions
import de.mikebrot.surface4touch.model.StorageVolumeInfo
import de.mikebrot.surface4touch.model.TouchSettings
import de.mikebrot.surface4touch.net.AudioStreamManager
import de.mikebrot.surface4touch.net.LocalFileManager
import de.mikebrot.surface4touch.net.SftpMediaStreamServer
import de.mikebrot.surface4touch.net.SshManager
import de.mikebrot.surface4touch.net.SurfaceBackgroundService
import de.mikebrot.surface4touch.net.UpdateManager
import de.mikebrot.surface4touch.ui.ActionBtn
import de.mikebrot.surface4touch.ui.FilesTab
import de.mikebrot.surface4touch.ui.MenuTab
import de.mikebrot.surface4touch.ui.PadTab
import de.mikebrot.surface4touch.ui.RemoteLiveTab
import de.mikebrot.surface4touch.ui.StatusTab
import de.mikebrot.surface4touch.ui.SurfaceColors
import de.mikebrot.surface4touch.ui.SurfaceTouchTheme
import de.mikebrot.surface4touch.ui.TermTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    companion object {
        @Volatile
        private var crashHandlerInstalled = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        createNotificationChannel()
        setContent {
            SurfaceTouchTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = SurfaceColors.Background
                ) {
                    SurfaceTouchApp()
                }
            }
        }
    }

    private fun installCrashLogger() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val appCtx = applicationContext
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val ver = try {
                    appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName ?: "?"
                } catch (_: Throwable) {
                    "?"
                }
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val report = "[$ts] Surface4Touch v$ver · Thread: ${thread.name}\n$sw\n"
                try {
                    File(appCtx.filesDir, "last-crash.txt").writeText(report)
                } catch (_: Throwable) {
                }
                try {
                    val dlDir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "Surface4Touch"
                    )
                    if (dlDir.exists() || dlDir.mkdirs()) {
                        File(dlDir, "last-crash.txt").writeText(report)
                    }
                } catch (_: Throwable) {
                }
            } catch (_: Throwable) {
            }
            prevHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun createNotificationChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            "surface_alerts",
            "Surface Pro 4 Hinweise",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        mgr.createNotificationChannel(ch)
    }
}

@Composable
private fun SurfaceTouchApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("surface4touch", Context.MODE_PRIVATE) }
    val ssh = remember { SshManager() }
    val audioStream = remember { AudioStreamManager() }
    val appVersion = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Throwable) {
            "?"
        }
    }

    var config by remember { mutableStateOf(loadConfig(prefs)) }
    var connectionEnabled by remember { mutableStateOf(prefs.getBoolean("connectionEnabled", true)) }
    var backgroundModeEnabled by remember { mutableStateOf(prefs.getBoolean("backgroundModeEnabled", true)) }
    var agentBridgeEnabled by remember { mutableStateOf(prefs.getBoolean("agentBridgeEnabled", true)) }
    var batteryUnrestricted by remember {
        mutableStateOf(
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.isIgnoringBatteryOptimizations(context.packageName) == true
        )
    }
    var hasNotifPerm by remember { mutableStateOf(hasNotificationPerm(context)) }
    var hasInstallPerm by remember { mutableStateOf(hasInstallPackagesPerm(context)) }
    var permSetupDismissed by remember { mutableStateOf(prefs.getBoolean("permSetupDismissed", false)) }
    var touch by remember { mutableStateOf(loadTouch(prefs)) }
    var activeTab by remember { mutableStateOf("status") }

    DisposableEffect(Unit) {
        SurfaceBackgroundService.onUserStopped = {
            backgroundModeEnabled = false
            prefs.edit().putBoolean("backgroundModeEnabled", false).apply()
        }
        onDispose {
            SurfaceBackgroundService.onUserStopped = null
            audioStream.stop()
            ssh.disconnect()
            SurfaceBackgroundService.stop(context)
        }
    }

    var status by remember { mutableStateOf(MonitorStatus()) }
    var diag by remember { mutableStateOf(DiagData()) }
    var discoveredHosts by remember { mutableStateOf<List<DiscoveredHost>>(emptyList()) }
    var statusMsg by remember { mutableStateOf("Bereit — unter Verbindung SSH-Login eintragen") }
    var updateInfo by remember { mutableStateOf(AppUpdateInfo()) }
    var collapsedSections by remember {
        mutableStateOf(prefs.getStringSet("collapsedSections", emptySet())?.toSet() ?: emptySet())
    }

    var chargeLimit by remember { mutableIntStateOf(prefs.getInt("chargeLimit", 80)) }
    var chargeAlertOn by remember { mutableStateOf(prefs.getBoolean("chargeAlertOn", false)) }
    var alertedLimit by remember { mutableStateOf(false) }
    var cpuMaxPct by remember { mutableIntStateOf(prefs.getInt("cpuMaxPct", 100)) }
    var autoCoolTemp by remember { mutableIntStateOf(prefs.getInt("autoCoolTemp", 75)) }
    var autoCoolOn by remember { mutableStateOf(prefs.getBoolean("autoCoolOn", true)) }
    var autoGovOn by remember { mutableStateOf(prefs.getBoolean("autoGovOn", false)) }

    // Menu tab state
    var menuParent by remember { mutableStateOf("root") }
    var menuQuery by remember { mutableStateOf("") }
    var menuResult by remember { mutableStateOf(OmarchyMenuResult()) }
    var menuMsg by remember { mutableStateOf("Omarchy Super+Space Menü") }
    var showPreview by remember { mutableStateOf(false) }
    var previewBytes by remember { mutableStateOf<ByteArray?>(null) }

    // Pad & integrated Game state (1-in-flight anti-backlog)
    var padMode by remember { mutableStateOf(prefs.getString("padMode", "pad") ?: "pad") }
    var padEnabled by remember { mutableStateOf(prefs.getBoolean("padEnabled", true)) }
    var padSens by remember { mutableIntStateOf(prefs.getInt("padSens", 4)) }
    var magicSens by remember { mutableIntStateOf(prefs.getInt("magicSens", 4)) }
    var gameSens by remember { mutableIntStateOf(prefs.getInt("gameSens", 4)) }
    var padAccX by remember { mutableFloatStateOf(0f) }
    var padAccY by remember { mutableFloatStateOf(0f) }
    var padSending by remember { mutableStateOf(false) }

    // Remote Live tab state
    var liveSettings by remember { mutableStateOf(loadLiveSettings(prefs)) }
    var liveFullscreen by remember { mutableStateOf(false) }
    var liveTopMin by remember { mutableStateOf(prefs.getBoolean("liveTopMin", false)) }
    var liveBottomMin by remember { mutableStateOf(prefs.getBoolean("liveBottomMin", false)) }
    var liveFrameBytes by remember { mutableStateOf<ByteArray?>(null) }
    var screenDims by remember { mutableStateOf(ScreenDimensions()) }
    var liveMsg by remember { mutableStateOf("Wischen = Maus · Tippen = Klick · 2 Finger = Zoom") }
    var audioMsg by remember { mutableStateOf("") }
    var liveVibeDraft by remember { mutableStateOf("") }
    var liveVibeTarget by remember { mutableStateOf(prefs.getString("liveVibeTarget", "type") ?: "type") }
    var liveVibeRunning by remember { mutableStateOf(false) }
    var liveVibeOutput by remember { mutableStateOf("") }
    var authPrompt by remember { mutableStateOf<AuthPromptInfo?>(null) }
    var dismissedAuthAddr by remember { mutableStateOf("") }
    var voiceDestination by remember { mutableStateOf("term") }

    // Files tab state (Surface + Handy internal + SD card / USB)
    var remoteDir by remember { mutableStateOf(prefs.getString("remoteDir", "/home/${config.user}") ?: "/home/${config.user}") }
    var localVolumes by remember { mutableStateOf(LocalFileManager.listLocalVolumes(context)) }
    var hasLocalStoragePerm by remember { mutableStateOf(LocalFileManager.hasAllFilesPermission(context)) }
    val surfaceVolume = remember(config.user) {
        StorageVolumeInfo(id = "surface", label = "Surface", rootPath = "/home/${config.user}", isRemote = true)
    }
    val allVolumes = remember(surfaceVolume, localVolumes) { listOf(surfaceVolume) + localVolumes }
    var activeVolumeId by remember { mutableStateOf(prefs.getString("activeVolumeId", "surface") ?: "surface") }
    val activeVolume = remember(allVolumes, activeVolumeId) {
        allVolumes.firstOrNull { it.id == activeVolumeId } ?: surfaceVolume
    }
    var localDirs by remember {
        mutableStateOf(
            localVolumes.associate { it.id to it.rootPath }
        )
    }
    val currentFileDir = if (activeVolume.isRemote) {
        remoteDir
    } else {
        localDirs[activeVolume.id] ?: activeVolume.rootPath
    }
    var filesResult by remember { mutableStateOf(RemoteFilesResult(dir = remoteDir)) }
    var fileMsg by remember { mutableStateOf("Tippen: Medien streamen / Ordner öffnen · ⋮ Menü · Doppeltipp frei: Kopfzeile") }
    var fileClipboard by remember { mutableStateOf<FileClipboard?>(null) }
    var fileBusy by remember { mutableStateOf(false) }
    var fileTransferProgress by remember { mutableStateOf<Float?>(null) }
    var fileTransferLabel by remember { mutableStateOf("") }
    var textEditorEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var textEditorContent by remember { mutableStateOf("") }
    var imagePreviewEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var imagePreviewBytes by remember { mutableStateOf<ByteArray?>(null) }
    var imagePreviewLoading by remember { mutableStateOf(false) }
    var videoStreamEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var videoStreamUrl by remember { mutableStateOf<String?>(null) }
    var videoStreamMime by remember { mutableStateOf("video/mp4") }
    var audioStreamEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var audioStreamUrl by remember { mutableStateOf<String?>(null) }
    var audioStreamMime by remember { mutableStateOf("audio/mpeg") }
    val mediaStreamServer = remember(ssh) { SftpMediaStreamServer(ssh) }
    DisposableEffect(mediaStreamServer) {
        onDispose { mediaStreamServer.stop() }
    }

    // Vibe Term state
    var agentName by remember { mutableStateOf(prefs.getString("agentName", "agy") ?: "agy") }
    var agentTarget by remember { mutableStateOf(prefs.getString("agentTarget", "surface") ?: "surface") }
    var vibeMode by remember { mutableStateOf(prefs.getString("vibeMode", "agent") ?: "agent") }
    var vibePromptDraft by remember { mutableStateOf("") }
    var terminalOutput by remember { mutableStateOf("") }
    var termRunning by remember { mutableStateOf(false) }

    var wifiFallbackBusy by remember { mutableStateOf(false) }
    var autoConnectBusy by remember { mutableStateOf(false) }

    fun hasCredentials(c: ConnectionConfig): Boolean =
        (c.useKeyAuth && c.privateKeyPem.isNotBlank()) || (!c.useKeyAuth && c.password.isNotBlank())

    fun savedWifiHost(c: ConnectionConfig): String =
        c.wifiHost.takeIf { it.isNotBlank() && it != "127.0.0.1" } ?: "192.168.178.99"

    fun autoConnectBest() {
        if (autoConnectBusy) return
        autoConnectBusy = true
        if (!connectionEnabled) {
            connectionEnabled = true
            prefs.edit().putBoolean("connectionEnabled", true).apply()
        }
        scope.launch {
            try {
                statusMsg = "Verbinde automatisch (prüfe Kabel & WLAN)..."
                val baseWifi = savedWifiHost(config)

                // 1. Check active ADB cable tunnel first
                if (ssh.probeAdbTunnel(config.monitorPort)) {
                    val updated = config.copy(host = "127.0.0.1", sshPort = 2222, connMode = "ADB")
                    config = updated
                    saveConfig(prefs, updated)
                    ssh.disconnect()
                    val st = ssh.fetchMonitorStatus(updated)
                    status = st
                    statusMsg = "Automatisch verbunden (ADB-Kabel · 127.0.0.1)"
                    if (hasCredentials(updated) && st.online) {
                        diag = ssh.fetchDiag(updated)
                    }
                    return@launch
                }

                // 2. Check USB tethering
                val usbIp = ssh.findUsbTetherHost(config.monitorPort)
                if (usbIp != null) {
                    val updated = config.copy(host = usbIp, sshPort = 22, connMode = "USB")
                    config = updated
                    saveConfig(prefs, updated)
                    ssh.disconnect()
                    val st = ssh.fetchMonitorStatus(updated)
                    status = st
                    statusMsg = "Automatisch verbunden (USB-Tether · $usbIp)"
                    if (hasCredentials(updated) && st.online) {
                        diag = ssh.fetchDiag(updated)
                    }
                    return@launch
                }

                // 3. Direct probe of saved Wi-Fi host (fast path)
                val directCfg = config.copy(host = baseWifi, wifiHost = baseWifi, sshPort = 22, connMode = "WLAN")
                val directSt = ssh.fetchMonitorStatus(directCfg)
                if (directSt.online) {
                    config = directCfg
                    saveConfig(prefs, directCfg)
                    ssh.disconnect()
                    status = directSt
                    statusMsg = "Automatisch verbunden (WLAN · $baseWifi)"
                    if (hasCredentials(directCfg)) {
                        diag = ssh.fetchDiag(directCfg)
                    }
                    return@launch
                }

                // 4. Full Wi-Fi scan
                statusMsg = "Suche Surface & Omarchy im WLAN..."
                val hosts = ssh.scanWifiHosts(baseWifi, config.monitorPort)
                discoveredHosts = hosts
                val best = hosts.firstOrNull()
                if (best != null) {
                    val updated = config.copy(host = best.ip, wifiHost = best.ip, sshPort = 22, connMode = "WLAN")
                    config = updated
                    saveConfig(prefs, updated)
                    ssh.disconnect()
                    val st = ssh.fetchMonitorStatus(updated)
                    status = st
                    statusMsg = "Automatisch verbunden (WLAN · ${best.name} · ${best.ip})"
                    if (hasCredentials(updated)) {
                        diag = ssh.fetchDiag(updated)
                    }
                    return@launch
                }

                // 5. Fallback cleanly to saved Wi-Fi host so app never stays stuck on 127.0.0.1
                config = directCfg
                saveConfig(prefs, directCfg)
                ssh.disconnect()
                status = directSt
                statusMsg = "Kein Surface erreichbar (ADB, USB & WLAN geprüft — nutze $baseWifi)"
            } finally {
                autoConnectBusy = false
            }
        }
    }

    fun switchBackToWifi(reason: String) {
        if (!connectionEnabled || wifiFallbackBusy) return
        wifiFallbackBusy = true
        scope.launch {
            try {
                val baseWifi = savedWifiHost(config)
                val directCfg = config.copy(host = baseWifi, wifiHost = baseWifi, sshPort = 22, connMode = "WLAN")
                val directSt = ssh.fetchMonitorStatus(directCfg)
                if (!connectionEnabled) return@launch
                val targetIp = if (directSt.online) {
                    baseWifi
                } else {
                    ssh.findWifiSurfaceHost(baseWifi, config.monitorPort) ?: baseWifi
                }
                if (!connectionEnabled) return@launch
                val updated = config.copy(host = targetIp, wifiHost = targetIp, sshPort = 22, connMode = "WLAN")
                config = updated
                saveConfig(prefs, updated)
                ssh.disconnect()
                val finalSt = if (targetIp == baseWifi && directSt.online) directSt else ssh.fetchMonitorStatus(updated)
                if (!connectionEnabled) return@launch
                status = finalSt
                statusMsg = if (finalSt.online) {
                    "$reason — automatisch auf WLAN verbunden ($targetIp)"
                } else {
                    "$reason — zurück auf WLAN ($targetIp)"
                }
                if (hasCredentials(updated) && finalSt.online) {
                    val dg = ssh.fetchDiag(updated)
                    if (connectionEnabled) diag = dg
                }
            } finally {
                wifiFallbackBusy = false
            }
        }
    }

    fun refreshAll() {
        if (!connectionEnabled) {
            statusMsg = "Verbindung & Streaming ausgeschaltet"
            return
        }
        scope.launch {
            var activeCfg = config
            var st = ssh.fetchMonitorStatus(activeCfg)
            if (!connectionEnabled) return@launch

            // Automatic fallback from ADB/USB back to WLAN when cable is unplugged or tunnel drops
            if (!st.online && activeCfg.autoCableConnect && (activeCfg.connMode == "ADB" || activeCfg.connMode == "USB")) {
                val baseWifi = savedWifiHost(activeCfg)
                val wifiCfg = activeCfg.copy(host = baseWifi, wifiHost = baseWifi, sshPort = 22, connMode = "WLAN")
                val wifiSt = ssh.fetchMonitorStatus(wifiCfg)
                if (!connectionEnabled) return@launch
                if (wifiSt.online) {
                    activeCfg = wifiCfg
                    config = wifiCfg
                    saveConfig(prefs, wifiCfg)
                    ssh.disconnect()
                    st = wifiSt
                    statusMsg = "Kabel getrennt — automatisch auf WLAN verbunden ($baseWifi)"
                } else if (!wifiFallbackBusy) {
                    switchBackToWifi("Kabel getrennt")
                    return@launch
                }
            }

            status = st
            if (hasCredentials(activeCfg)) {
                val dg = ssh.fetchDiag(activeCfg)
                if (!connectionEnabled) return@launch
                diag = dg
                if (dg.ok && chargeAlertOn && dg.acOnline && dg.batPct >= chargeLimit && !alertedLimit) {
                    alertedLimit = true
                    sendBatteryAlert(context, chargeLimit, dg.batPct)
                } else if (!dg.acOnline || dg.batPct < chargeLimit) {
                    alertedLimit = false
                }
            }
        }
    }

    fun setConnectionEnabled(enabled: Boolean) {
        if (enabled == connectionEnabled) return
        if (!enabled) {
            val needsUnmute = activeTab == "live" && liveSettings.audioEnabled && liveSettings.muteSurfaceOnAudio
            connectionEnabled = false
            prefs.edit().putBoolean("connectionEnabled", false).apply()
            audioStream.stop()
            audioMsg = ""
            authPrompt = null
            liveFrameBytes = null
            liveMsg = "Verbindung & Streaming ausgeschaltet"
            statusMsg = "Verbindung & Streaming ausgeschaltet"
            if (needsUnmute) {
                scope.launch {
                    try {
                        ssh.setSurfaceAudioMuted(config, false)
                    } catch (_: Throwable) {
                    } finally {
                        ssh.disconnect()
                    }
                }
            } else {
                ssh.disconnect()
            }
        } else {
            connectionEnabled = true
            prefs.edit().putBoolean("connectionEnabled", true).apply()
            statusMsg = "Verbindung & Streaming eingeschaltet — verbinde..."
            liveMsg = "Verbinde Live-Stream..."
            refreshAll()
        }
    }

    fun refreshMenu(parent: String = menuParent, query: String = menuQuery) {
        scope.launch {
            if (!connectionEnabled) {
                menuMsg = "Verbindung & Streaming sind ausgeschaltet"
                return@launch
            }
            if (!hasCredentials(config)) {
                menuMsg = "Bitte zuerst unter Status den SSH-Login speichern"
                return@launch
            }
            menuResult = ssh.fetchOmarchyMenu(config, parent, query)
        }
    }

    fun refreshFiles(
        dir: String = currentFileDir,
        vol: StorageVolumeInfo = activeVolume
    ) {
        scope.launch {
            if (vol.isRemote) {
                if (!connectionEnabled) {
                    fileMsg = "Verbindung & Streaming sind ausgeschaltet"
                    return@launch
                }
                if (!hasCredentials(config)) {
                    fileMsg = "Bitte zuerst unter Status den SSH-Login speichern"
                    return@launch
                }
                fileMsg = "Lade $dir..."
                val res = ssh.listRemoteFiles(config, dir)
                filesResult = res
                fileMsg = if (res.ok) "${res.items.size} Einträge in ${res.dir}" else res.error
            } else {
                hasLocalStoragePerm = LocalFileManager.hasAllFilesPermission(context)
                fileMsg = "Lade $dir..."
                val res = LocalFileManager.listLocalFiles(dir, vol.rootPath)
                filesResult = res
                fileMsg = if (res.ok) "${res.items.size} Einträge in ${res.dir}" else res.error
            }
        }
    }

    // Refresh local volumes & All-Files permission when returning from Android Settings
    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        if (owner == null) {
            onDispose { }
        } else {
            val obs = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val permNow = LocalFileManager.hasAllFilesPermission(context)
                    val volsNow = LocalFileManager.listLocalVolumes(context)
                    hasLocalStoragePerm = permNow
                    localVolumes = volsNow
                    batteryUnrestricted = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                        ?.isIgnoringBatteryOptimizations(context.packageName) == true
                    hasNotifPerm = hasNotificationPerm(context)
                    hasInstallPerm = hasInstallPackagesPerm(context)
                    if (activeTab == "files" && !activeVolume.isRemote) {
                        refreshFiles(currentFileDir, activeVolume)
                    }
                }
            }
            owner.lifecycle.addObserver(obs)
            onDispose { owner.lifecycle.removeObserver(obs) }
        }
    }

    fun pumpPadMoves() {
        if (!connectionEnabled || !padEnabled || padSending) return
        if (abs(padAccX) < 3f && abs(padAccY) < 3f) return
        val mx = padAccX.roundToInt()
        val my = padAccY.roundToInt()
        padAccX = 0f
        padAccY = 0f
        padSending = true
        scope.launch {
            ssh.sendInput(config, "/move", JSONObject().put("dx", mx).put("dy", my))
            padSending = false
            if (connectionEnabled && padEnabled && (activeTab == "pad" || activeTab == "live") && (abs(padAccX) >= 2f || abs(padAccY) >= 2f)) {
                pumpPadMoves()
            }
        }
    }

    // Auto-detect USB cable connect (ADB / USB-Tethering) and disconnect (fallback back to WLAN)
    DisposableEffect(config.autoCableConnect, connectionEnabled) {
        if (!config.autoCableConnect || !connectionEnabled) {
            onDispose { }
        } else {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val act = intent?.action ?: return
                    val connected = when (act) {
                        Intent.ACTION_POWER_CONNECTED -> true
                        Intent.ACTION_POWER_DISCONNECTED -> false
                        "android.hardware.usb.action.USB_STATE" -> intent.getBooleanExtra("connected", false)
                        else -> return
                    }
                    if (!connected) {
                        if (config.connMode == "ADB" || config.connMode == "USB") {
                            switchBackToWifi("USB-Kabel getrennt")
                        }
                        return
                    }
                    scope.launch {
                        statusMsg = "USB-Kabel erkannt — prüfe ADB-Tunnel & USB-Tethering..."
                        delay(2000)
                        if (!connectionEnabled) return@launch
                        if (ssh.probeAdbTunnel(config.monitorPort)) {
                            val updated = config.copy(host = "127.0.0.1", sshPort = 2222, connMode = "ADB")
                            config = updated
                            saveConfig(prefs, updated)
                            ssh.disconnect()
                            statusMsg = "Automatisch über ADB-Kabel verbunden (127.0.0.1:2222)"
                            refreshAll()
                        } else {
                            val usbIp = ssh.findUsbTetherHost(config.monitorPort)
                            if (usbIp != null) {
                                val updated = config.copy(host = usbIp, sshPort = 22, connMode = "USB")
                                config = updated
                                saveConfig(prefs, updated)
                                ssh.disconnect()
                                statusMsg = "Automatisch über USB-Tethering verbunden ($usbIp)"
                                refreshAll()
                            } else {
                                statusMsg = "USB-Kabel angeschlossen — für Direktverbindung USB-Debugging oder USB-Tethering aktivieren"
                            }
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction("android.hardware.usb.action.USB_STATE")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
            onDispose {
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: Throwable) {
                }
            }
        }
    }

    // Keep Android Foreground Service & local AI Bridge running while backgroundModeEnabled & connectionEnabled
    LaunchedEffect(connectionEnabled, backgroundModeEnabled, agentBridgeEnabled, status.online, status.hostname, config.host, config.connMode) {
        if (connectionEnabled && backgroundModeEnabled) {
            val label = if (status.online) {
                "Verbunden mit ${status.hostname.ifBlank { config.host }} (${config.connMode})"
            } else {
                "Hintergrundbetrieb aktiv (${config.connMode} · ${config.host})"
            }
            SurfaceBackgroundService.startOrUpdate(context, label, agentBridgeEnabled)
        } else {
            SurfaceBackgroundService.stop(context)
        }
    }

    // Periodic refresh while active
    LaunchedEffect(config, connectionEnabled) {
        if (!connectionEnabled) return@LaunchedEffect
        while (connectionEnabled) {
            refreshAll()
            delay(6000)
        }
    }

    // Handle Android Back button to exit Landscape Fullscreen cleanly
    BackHandler(enabled = liveFullscreen) {
        liveFullscreen = false
    }

    // Apply Landscape orientation & immersive bars when Remote Live Fullscreen is active
    DisposableEffect(activeTab, liveFullscreen) {
        val fs = activeTab == "live" && liveFullscreen
        activity?.let { act ->
            act.requestedOrientation = if (fs) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (fs) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (fs) {
                activity?.let { act ->
                    act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    WindowCompat.getInsetsController(act.window, act.window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    // Remote Live high-speed persistent stream (or single still frame)
    LaunchedEffect(activeTab, connectionEnabled, liveSettings.mode, liveSettings.speed, liveSettings.quality, config) {
        if (!connectionEnabled) {
            liveFrameBytes = null
            if (activeTab == "live") {
                liveMsg = "Verbindung & Streaming ausgeschaltet"
            }
            return@LaunchedEffect
        }
        if (activeTab == "live" && hasCredentials(config)) {
            screenDims = ssh.fetchScreenDimensions(config)
            val (scale, qual) = liveQualityParams(liveSettings.quality)
            if (liveSettings.mode == "still") {
                if (liveFrameBytes == null) {
                    liveMsg = "Lade Standbild..."
                    val f = ssh.captureLiveFrame(config, scale, qual)
                    if (f != null && connectionEnabled) {
                        liveFrameBytes = f
                        liveMsg = "Standbild (${screenDims.width}x${screenDims.height})"
                    } else if (connectionEnabled) {
                        liveMsg = "Kein Bild empfangen — SSH/grim prüfen"
                    }
                }
            } else {
                val minIntervalMs = liveSpeedIntervalMs(liveSettings.speed)
                liveMsg = "Verbinde schnellen Live-Stream..."
                while (activeTab == "live" && connectionEnabled && liveSettings.mode == "live") {
                    var frames = 0
                    ssh.streamLiveFrames(config, scale, qual, minIntervalMs) { bytes ->
                        if (connectionEnabled) {
                            liveFrameBytes = bytes
                            frames++
                            if (frames == 1 || frames % 12 == 0) {
                                liveMsg = "Live (${screenDims.width}x${screenDims.height} · ${liveSettings.speed}/${liveSettings.quality})"
                            }
                        }
                    }
                    if (activeTab == "live" && connectionEnabled && liveSettings.mode == "live") {
                        liveMsg = "Stream neu verbinden..."
                        delay(800)
                    }
                }
            }
        }
    }

    // Live Linux Audio Streaming (PipeWire -> Android AudioTrack)
    LaunchedEffect(activeTab, connectionEnabled, liveSettings.audioEnabled, liveSettings.audioQuality, liveSettings.audioBuffer, liveSettings.muteSurfaceOnAudio, config) {
        if (connectionEnabled && activeTab == "live" && liveSettings.audioEnabled && hasCredentials(config)) {
            if (liveSettings.muteSurfaceOnAudio) {
                ssh.setSurfaceAudioMuted(config, true)
            }
            try {
                audioStream.streamLoop(
                    cfg = config,
                    audioQuality = liveSettings.audioQuality,
                    audioBuffer = liveSettings.audioBuffer,
                    onStatus = { audioMsg = it }
                )
            } finally {
                audioStream.stop()
                audioMsg = ""
                if (connectionEnabled && liveSettings.muteSurfaceOnAudio) {
                    withContext(NonCancellable) {
                        try {
                            ssh.setSurfaceAudioMuted(config, false)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        } else {
            audioStream.stop()
            audioMsg = ""
        }
    }

    // Automatic Linux Admin / Polkit Password Prompt Watcher while in Remote Live
    LaunchedEffect(activeTab, connectionEnabled, config) {
        if (connectionEnabled && activeTab == "live" && hasCredentials(config)) {
            while (connectionEnabled && activeTab == "live") {
                val detected = ssh.detectAuthPrompt(config)
                if (detected != null) {
                    if (detected.address != dismissedAuthAddr && authPrompt == null) {
                        authPrompt = detected
                    }
                } else {
                    if (dismissedAuthAddr.isNotEmpty()) dismissedAuthAddr = ""
                }
                delay(1500)
            }
        }
    }

    // Android native speech recognizer shared by Vibe Term & Remote Live
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                if (voiceDestination == "live") {
                    liveVibeDraft = if (liveVibeDraft.isBlank()) spoken else "$liveVibeDraft $spoken"
                } else {
                    vibePromptDraft = if (vibePromptDraft.isBlank()) spoken else "$vibePromptDraft $spoken"
                }
            }
        }
    }

    // File picker: Import SSH Private Key
    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                val pem = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                if (pem.contains("PRIVATE KEY")) {
                    val updated = config.copy(privateKeyPem = pem, useKeyAuth = true)
                    config = updated
                    saveConfig(prefs, updated)
                    ssh.disconnect()
                    statusMsg = "SSH-Schlüssel importiert! Verbindung wird getestet..."
                    refreshAll()
                } else {
                    statusMsg = "Datei enthält keinen gültigen PRIVATE KEY"
                }
            } catch (e: Exception) {
                statusMsg = "Schlüssel-Import fehlgeschlagen: ${e.message}"
            }
        }
    }

    // File picker: Upload file to Surface via SFTP
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val fileName = queryFileName(context, uri) ?: "upload_${System.currentTimeMillis()}"
                fileMsg = "Lade $fileName hoch..."
                val res = context.contentResolver.openInputStream(uri)?.use { ins ->
                    ssh.uploadFile(config, remoteDir, fileName, ins)
                } ?: Result.failure(IllegalStateException("Datei konnte nicht geöffnet werden"))
                fileMsg = if (res.isSuccess) "Hochgeladen: $fileName" else "Upload-Fehler: ${res.exceptionOrNull()?.message}"
                refreshFiles(remoteDir, surfaceVolume)
            }
        }
    }

    fun runAdminAction(label: String, script: String, useSudo: Boolean = true) {
        scope.launch {
            if (!connectionEnabled) {
                statusMsg = "Verbindung & Streaming sind ausgeschaltet"
                return@launch
            }
            if (!hasCredentials(config)) {
                statusMsg = "Bitte zuerst SSH-Login unter Verbindung speichern"
                return@launch
            }
            statusMsg = "$label..."
            val res = if (useSudo) ssh.execSudo(config, script) else ssh.exec(config, script, timeoutMs = 30000)
            statusMsg = if (res.exitCode == 0) {
                "Fertig: $label"
            } else {
                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                "Fehler bei $label: ${err.ifBlank { "Exit ${res.exitCode}" }}"
            }
            refreshAll()
        }
    }

    val isEdgeFullscreen = activeTab == "live" && liveFullscreen

    Column(
        modifier = if (isEdgeFullscreen) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        },
        verticalArrangement = Arrangement.spacedBy(if (isEdgeFullscreen) 0.dp else 8.dp)
    ) {
        // Top 6-Tab Switcher (hidden in Landscape Fullscreen) — Version badge lives only in Status header
        if (!isEdgeFullscreen) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ActionBtn("Status", if (activeTab == "status") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                        liveFullscreen = false
                        activeTab = "status"
                        refreshAll()
                    }
                    ActionBtn("Supermenü", if (activeTab == "menu") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                        liveFullscreen = false
                        activeTab = "menu"
                        if (!connectionEnabled) {
                            menuMsg = "Verbindung & Streaming sind ausgeschaltet"
                        } else {
                            menuMsg = "Supermenü auf dem Surface geöffnet"
                            scope.launch {
                                ssh.runOmarchyAction(config, "summon", menuParent)
                                refreshMenu(menuParent, menuQuery)
                            }
                        }
                    }
                    ActionBtn("Pad", if (activeTab == "pad") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                        liveFullscreen = false
                        activeTab = "pad"
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ActionBtn("Remote Live", if (activeTab == "live") SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                        activeTab = "live"
                    }
                    ActionBtn("Files", if (activeTab == "files") SurfaceColors.Yellow else SurfaceColors.Muted, Modifier.weight(1f)) {
                        liveFullscreen = false
                        activeTab = "files"
                        hasLocalStoragePerm = LocalFileManager.hasAllFilesPermission(context)
                        localVolumes = LocalFileManager.listLocalVolumes(context)
                        refreshFiles(currentFileDir, activeVolume)
                    }
                    ActionBtn("Vibe Term", if (activeTab == "term") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                        liveFullscreen = false
                        activeTab = "term"
                    }
                }
            }
        }

        // Active Tab Body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeTab) {
                "status" -> StatusTab(
                    appVersion = appVersion,
                    connectionEnabled = connectionEnabled,
                    updateInfo = updateInfo,
                    collapsedSections = collapsedSections,
                    config = config,
                    status = status,
                    diag = diag,
                    touch = touch,
                    statusMsg = statusMsg,
                    discoveredHosts = discoveredHosts,
                    autoConnectBusy = autoConnectBusy,
                    backgroundModeEnabled = backgroundModeEnabled,
                    agentBridgeEnabled = agentBridgeEnabled,
                    batteryUnrestricted = batteryUnrestricted,
                    chargeLimit = chargeLimit,
                    chargeAlertOn = chargeAlertOn,
                    cpuMaxPct = cpuMaxPct,
                    autoCoolTemp = autoCoolTemp,
                    autoCoolOn = autoCoolOn,
                    autoGovOn = autoGovOn,
                    onToggleSection = { sectionId ->
                        val next = if (sectionId in collapsedSections) {
                            collapsedSections - sectionId
                        } else {
                            collapsedSections + sectionId
                        }
                        collapsedSections = next
                        prefs.edit().putStringSet("collapsedSections", next).apply()
                    },
                    onToggleConnection = {
                        setConnectionEnabled(!connectionEnabled)
                    },
                    onAutoConnect = {
                        autoConnectBest()
                    },
                    onUpdateClick = {
                        scope.launch {
                            val savedFile = updateInfo.localApkPath.takeIf { it.isNotBlank() }?.let { File(it) }
                            if (savedFile != null && savedFile.exists()) {
                                val opened = UpdateManager.openApkWithChooser(context, savedFile)
                                if (opened.isFailure) {
                                    updateInfo = updateInfo.copy(
                                        message = "Installer konnte nicht geöffnet werden: ${opened.exceptionOrNull()?.message ?: "Fehler"}"
                                    )
                                }
                                return@launch
                            }
                            if (updateInfo.hasUpdate && updateInfo.apkUrl.isNotBlank()) {
                                updateInfo = updateInfo.copy(
                                    downloading = true,
                                    message = "Lade v${updateInfo.latestVersion} lokal herunter..."
                                )
                                val dl = UpdateManager.downloadApkLocally(
                                    context = context,
                                    apkUrl = updateInfo.apkUrl,
                                    version = updateInfo.latestVersion
                                )
                                updateInfo = if (dl.isSuccess) {
                                    val file = dl.getOrThrow()
                                    updateInfo.copy(
                                        downloading = false,
                                        localApkPath = file.absolutePath,
                                        message = "Gespeichert: ${file.name} (${file.parentFile?.name ?: "Lokal"}) — tippe für Installer-Auswahl"
                                    )
                                } else {
                                    updateInfo.copy(
                                        downloading = false,
                                        message = "Download fehlgeschlagen: ${dl.exceptionOrNull()?.message ?: "Fehler"}"
                                    )
                                }
                                return@launch
                            }

                            updateInfo = updateInfo.copy(checking = true, localApkPath = "", message = "Prüfe GitHub Releases...")
                            val checked = UpdateManager.checkLatestRelease(appVersion)
                            if (checked.hasUpdate && checked.apkUrl.isNotBlank()) {
                                updateInfo = checked.copy(
                                    downloading = true,
                                    message = "v${checked.latestVersion} gefunden — speichere APK lokal..."
                                )
                                val dl = UpdateManager.downloadApkLocally(
                                    context = context,
                                    apkUrl = checked.apkUrl,
                                    version = checked.latestVersion
                                )
                                updateInfo = if (dl.isSuccess) {
                                    val file = dl.getOrThrow()
                                    checked.copy(
                                        downloading = false,
                                        localApkPath = file.absolutePath,
                                        message = "Gespeichert: ${file.absolutePath}"
                                    )
                                } else {
                                    checked.copy(
                                        downloading = false,
                                        message = "v${checked.latestVersion} gefunden, Download fehlgeschlagen: ${dl.exceptionOrNull()?.message ?: "Fehler"}"
                                    )
                                }
                            } else {
                                updateInfo = checked
                            }
                        }
                    },
                    onTouchChange = {
                        touch = it
                        saveTouch(prefs, it)
                    },
                    onChargeLimitChange = {
                        chargeLimit = it
                        alertedLimit = false
                        prefs.edit().putInt("chargeLimit", it).apply()
                    },
                    onChargeAlertToggle = {
                        chargeAlertOn = !chargeAlertOn
                        alertedLimit = false
                        prefs.edit().putBoolean("chargeAlertOn", chargeAlertOn).apply()
                    },
                    onCpuMaxPctChange = {
                        cpuMaxPct = it
                        prefs.edit().putInt("cpuMaxPct", it).apply()
                    },
                    onAutoCoolTempChange = {
                        autoCoolTemp = it
                        prefs.edit().putInt("autoCoolTemp", it).apply()
                    },
                    onAutoCoolToggle = {
                        autoCoolOn = !autoCoolOn
                        prefs.edit().putBoolean("autoCoolOn", autoCoolOn).apply()
                    },
                    onAutoGovToggle = {
                        autoGovOn = !autoGovOn
                        prefs.edit().putBoolean("autoGovOn", autoGovOn).apply()
                    },
                    onApplyTouch = {
                        val tDis = if (touch.touchEnabled) "false" else "true"
                        val sDis = if (touch.stylusEnabled) "false" else "true"
                        val palm = if (touch.disableOnPalm) "true" else "false"
                        val stLock = if (touch.disableOnStylus) "true" else "false"
                        val ov = String.format(Locale.US, "%.1f", touch.overshootTenths / 10.0)
                        val stab = String.format(Locale.US, "%.2f", touch.stabHundredths / 100.0)
                        val szMax = String.format(Locale.US, "%.1f", touch.sizeMaxTenths / 10.0)
                        val script = """
                            cat > /etc/iptsd.conf <<'EOF'
                            [Config]

                            [Touchscreen]
                            Disable = $tDis
                            DisableOnPalm = $palm
                            DisableOnStylus = $stLock
                            Overshoot = $ov

                            [Contacts]
                            ActivationThreshold = ${touch.actThresh}
                            DeactivationThreshold = ${touch.deactThresh}
                            PositionThresholdMin = $stab
                            SizeMin = 0.2
                            SizeMax = $szMax

                            [Stylus]
                            Disable = $sDis
                            EOF
                            for u in $(systemctl list-units --plain --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do systemctl reset-failed "${'$'}u" 2>/dev/null || true; systemctl restart "${'$'}u"; done
                        """.trimIndent()
                        runAdminAction("Touch-Fokus anwenden", script, useSudo = true)
                    },
                    onRunCpuProfile = { prof, turbo ->
                        val nt = if (turbo) "0" else "1"
                        runAdminAction(
                            "CPU-Profil $prof",
                            "powerprofilesctl set $prof && echo $nt > /sys/devices/system/cpu/intel_pstate/no_turbo",
                            useSudo = true
                        )
                    },
                    onApplyCpuLimit = {
                        runAdminAction(
                            "CPU-Limit $cpuMaxPct%",
                            "echo $cpuMaxPct > /sys/devices/system/cpu/intel_pstate/max_perf_pct",
                            useSudo = true
                        )
                    },
                    onSetGovernor = { gov ->
                        val epp = if (gov == "powersave") "balance_power" else "performance"
                        runAdminAction(
                            "Governor $gov",
                            "echo $gov | tee /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor >/dev/null && (echo $epp | tee /sys/devices/system/cpu/cpu*/cpufreq/energy_performance_preference >/dev/null 2>&1 || true)",
                            useSudo = true
                        )
                    },
                    onInstallAutoCool = {
                        val en = if (autoCoolOn) "true" else "false"
                        val gv = if (autoGovOn) "true" else "false"
                        runAdminAction(
                            "Auto-Regelung ($autoCoolTemp °C)",
                            "bash /home/${config.user}/.local/bin/install-auto-cool.sh $en $autoCoolTemp balanced $gv",
                            useSudo = true
                        )
                    },
                    onInstallMarvellWake = {
                        val script = """
                            printf 'options mwifiex disable_auto_ds=1\noptions btusb enable_autosuspend=n\n' > /etc/modprobe.d/surface-marvell.conf
                            mkdir -p /etc/NetworkManager/conf.d /usr/lib/systemd/system-sleep
                            printf '[device]\nwifi.scan-rand-mac-address=no\n' > /etc/NetworkManager/conf.d/90-surface-marvell.conf
                            cat > /usr/lib/systemd/system-sleep/surface-resume.sh <<'HOOK'
                            #!/bin/sh
                            case "$1" in
                              post)
                                iw dev wlp1s0 set power_save off 2>/dev/null || true
                                rfkill block bluetooth 2>/dev/null || true
                                sleep 1
                                rfkill unblock bluetooth 2>/dev/null || true
                                systemctl restart bluetooth 2>/dev/null || true
                                systemctl stop surface-touch-resume-check.service 2>/dev/null || true
                                systemctl reset-failed surface-touch-resume-check.service 2>/dev/null || true
                                systemd-run --no-block --collect --unit=surface-touch-resume-check /bin/sh -c '
                                  sleep 4
                                  if pgrep -x iptsd >/dev/null 2>&1 && systemctl list-units --plain --type=service --state=active --no-legend "iptsd*" | grep -q .; then
                                    exit 0
                                  fi
                                  for u in $(systemctl list-units --plain --type=service --all --no-legend "iptsd*" | awk "{print \$1}"); do
                                    systemctl stop "${'$'}u" 2>/dev/null || true
                                    systemctl reset-failed "${'$'}u" 2>/dev/null || true
                                  done
                                  modprobe -r ipts 2>/dev/null || true
                                  sleep 1
                                  modprobe ipts 2>/dev/null || true
                                  sleep 2
                                  if ! pgrep -x iptsd >/dev/null 2>&1; then
                                    dev=$(iptsd-find-hidraw 2>/dev/null | head -n1)
                                    if [ -n "${'$'}dev" ]; then
                                      systemctl start "iptsd@$(systemd-escape --path "${'$'}dev").service" 2>/dev/null || true
                                    fi
                                  fi
                                ' >/dev/null 2>&1 || true
                                ;;
                            esac
                            HOOK
                            chmod +x /usr/lib/systemd/system-sleep/surface-resume.sh
                            iw dev wlp1s0 set power_save off 2>/dev/null || true
                        """.trimIndent()
                        runAdminAction("Marvell & Wake-Fix", script, useSudo = true)
                    },
                    onBluetoothReset = {
                        runAdminAction(
                            "Bluetooth Reset",
                            "rfkill block bluetooth 2>/dev/null || true; sleep 1; rfkill unblock bluetooth 2>/dev/null || true; systemctl restart bluetooth && bluetoothctl power on",
                            useSudo = true
                        )
                    },
                    onBtAudioFix = {
                        runAdminAction("BT-Audio Anti-Stottern", "~/.local/bin/surface-bt-audio-fix", useSudo = false)
                    },
                    onWifiPsOff = {
                        runAdminAction("WLAN PowerSave aus", "iw dev wlp1s0 set power_save off", useSudo = true)
                    },
                    onUsbEject = {
                        runAdminAction(
                            "USB auswerfen",
                            "for d in \$(lsblk -ndo NAME,TRAN | awk '\$2==\"usb\" {print \$1}'); do for p in \$(lsblk -nlo PATH /dev/\$d); do umount \$p 2>/dev/null || true; done; udisksctl power-off -b /dev/\$d 2>/dev/null || true; done",
                            useSudo = true
                        )
                    },
                    onHibernate = {
                        runAdminAction("Ruhezustand", "systemctl hibernate", useSudo = true)
                    },
                    onRestartIptsd = {
                        val script = """
                            for u in $(systemctl list-units --plain --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do
                              systemctl stop "${'$'}u" 2>/dev/null || true
                              systemctl reset-failed "${'$'}u" 2>/dev/null || true
                            done
                            modprobe -r ipts 2>/dev/null || true
                            sleep 1
                            modprobe ipts 2>/dev/null || true
                            sleep 2
                            if ! pgrep -x iptsd >/dev/null 2>&1; then
                              dev=$(iptsd-find-hidraw 2>/dev/null | head -n1)
                              [ -n "${'$'}dev" ] && systemctl start "iptsd@$(systemd-escape --path "${'$'}dev").service"
                            fi
                            pgrep -x iptsd >/dev/null 2>&1
                        """.trimIndent()
                        runAdminAction("iptsd Neustart", script, useSudo = true)
                    },
                    onSetBootDefault = {
                        runAdminAction("Boot: Surface", "/home/${config.user}/.local/bin/surface-boot-default", useSudo = true)
                    },
                    onRebootSurface = {
                        runAdminAction("Neustart", "systemctl reboot -i", useSudo = true)
                    },
                    onSwitchWifi = {
                        scope.launch {
                            statusMsg = "Suche Surface & Omarchy Linux im WLAN..."
                            val hosts = ssh.scanWifiHosts(config.wifiHost, config.monitorPort)
                            discoveredHosts = hosts
                            val best = hosts.firstOrNull()
                            if (best != null) {
                                val updated = config.copy(host = best.ip, wifiHost = best.ip, sshPort = 22, connMode = "WLAN")
                                config = updated
                                saveConfig(prefs, updated)
                                ssh.disconnect()
                                val kindTxt = when (best.kind) {
                                    "surface" -> "Surface"
                                    "omarchy" -> "Omarchy Linux"
                                    else -> "Linux SSH"
                                }
                                statusMsg = if (hosts.size > 1) {
                                    "${hosts.size} Geräte im WLAN gefunden — verbunden mit $kindTxt (${best.ip})"
                                } else {
                                    "$kindTxt im WLAN gefunden: ${best.name} (${best.ip})"
                                }
                                refreshAll()
                            } else {
                                val updated = config.copy(host = config.wifiHost, sshPort = 22, connMode = "WLAN")
                                config = updated
                                saveConfig(prefs, updated)
                                ssh.disconnect()
                                statusMsg = "Kein Surface/Omarchy im WLAN gefunden (nutze ${updated.host})"
                                refreshAll()
                            }
                        }
                    },
                    onSelectDiscoveredHost = { dh ->
                        val updated = config.copy(host = dh.ip, wifiHost = dh.ip, sshPort = 22, connMode = "WLAN")
                        config = updated
                        saveConfig(prefs, updated)
                        ssh.disconnect()
                        statusMsg = "Verbunden mit ${dh.name} (${dh.ip})"
                        refreshAll()
                    },
                    onScanUsbTether = {
                        scope.launch {
                            statusMsg = "Suche Surface über USB-Tethering..."
                            val found = ssh.findUsbTetherHost(config.monitorPort)
                            if (found != null) {
                                val updated = config.copy(host = found, sshPort = 22, connMode = "USB")
                                config = updated
                                saveConfig(prefs, updated)
                                ssh.disconnect()
                                statusMsg = "USB-Tethering verbunden: $found"
                                refreshAll()
                            } else {
                                statusMsg = "Surface über USB-Tethering nicht gefunden — erst am Handy einschalten"
                            }
                        }
                    },
                    onSwitchAdbCable = {
                        scope.launch {
                            statusMsg = "Prüfe ADB-Kabel-Tunnel (127.0.0.1)..."
                            if (ssh.probeAdbTunnel(config.monitorPort)) {
                                val updated = config.copy(host = "127.0.0.1", sshPort = 2222, connMode = "ADB")
                                config = updated
                                saveConfig(prefs, updated)
                                ssh.disconnect()
                                statusMsg = "ADB-Kabel verbunden (127.0.0.1:2222)"
                                refreshAll()
                            } else {
                                statusMsg = "Kein ADB-Tunnel aktiv — Kabel mit USB-Debugging anstecken oder ADB Pair/Connect nutzen"
                            }
                        }
                    },
                    onToggleAutoCable = {
                        val updated = config.copy(autoCableConnect = !config.autoCableConnect)
                        config = updated
                        saveConfig(prefs, updated)
                        statusMsg = if (updated.autoCableConnect) "Auto-Verbindung bei USB-Kabel aktiviert" else "Auto-Verbindung bei USB-Kabel deaktiviert"
                    },
                    onToggleBackgroundMode = {
                        val next = !backgroundModeEnabled
                        backgroundModeEnabled = next
                        prefs.edit().putBoolean("backgroundModeEnabled", next).apply()
                        if (!next) {
                            SurfaceBackgroundService.stop(context)
                            statusMsg = "Hintergrundbetrieb deaktiviert"
                        } else {
                            statusMsg = "Hintergrundbetrieb aktiviert (Vordergrund-Dienst + WakeLock)"
                        }
                    },
                    onToggleAgentBridge = {
                        val next = !agentBridgeEnabled
                        agentBridgeEnabled = next
                        prefs.edit().putBoolean("agentBridgeEnabled", next).apply()
                        if (next && !backgroundModeEnabled) {
                            backgroundModeEnabled = true
                            prefs.edit().putBoolean("backgroundModeEnabled", true).apply()
                        }
                        statusMsg = if (next) {
                            "KI-Bridge aktiviert (lokal auf 127.0.0.1:8797)"
                        } else {
                            "KI-Bridge deaktiviert"
                        }
                    },
                    onRequestBatteryUnrestricted = {
                        try {
                            val reqIntent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(reqIntent)
                        } catch (_: Throwable) {
                            try {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                                try {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Throwable) {
                                    statusMsg = "Akku-Einstellungen konnten nicht geöffnet werden"
                                }
                            }
                        }
                    },
                    onAdbPair = { addr, code ->
                        scope.launch {
                            if (addr.isBlank() || code.isBlank()) {
                                statusMsg = "Bitte Pairing IP:Port und 6-stelligen Code eingeben"
                                return@launch
                            }
                            statusMsg = "Führe ADB Pair auf dem Surface aus..."
                            val res = ssh.runAdbPair(config, addr, code)
                            val out = (res.stdout + " " + res.stderr).trim().lines().lastOrNull().orEmpty()
                            statusMsg = "ADB Pair: ${out.ifBlank { "Exit ${res.exitCode}" }}"
                        }
                    },
                    onAdbConnect = { addr ->
                        scope.launch {
                            if (addr.isBlank()) {
                                statusMsg = "Bitte ADB Connect IP:Port eingeben"
                                return@launch
                            }
                            statusMsg = "Verbinde ADB auf dem Surface..."
                            val res = ssh.runAdbConnect(config, addr)
                            val out = (res.stdout + " " + res.stderr).trim().lines().lastOrNull().orEmpty()
                            statusMsg = "ADB Connect: ${out.ifBlank { "Exit ${res.exitCode}" }}"
                        }
                    },
                    onInstallAdbBridge = {
                        val script = """
                            mkdir -p ~/.local/bin ~/.config/systemd/user
                            cat > ~/.local/bin/surface-adb-bridge <<'EOF'
                            #!/usr/bin/env bash
                            set -u
                            command -v adb >/dev/null 2>&1 || exit 0
                            for d in $(adb devices 2>/dev/null | awk 'NR>1 && $2=="device" {print $1}'); do
                              adb -s "${'$'}d" reverse tcp:2222 tcp:22 >/dev/null 2>&1 || true
                              adb -s "${'$'}d" reverse tcp:8799 tcp:8799 >/dev/null 2>&1 || true
                            done
                            EOF
                            chmod +x ~/.local/bin/surface-adb-bridge
                            cat > ~/.config/systemd/user/surface-adb-bridge.service <<'EOF'
                            [Unit]
                            Description=Surface ADB reverse tunnel
                            [Service]
                            Type=oneshot
                            ExecStart=%h/.local/bin/surface-adb-bridge
                            EOF
                            cat > ~/.config/systemd/user/surface-adb-bridge.timer <<'EOF'
                            [Unit]
                            Description=Keep Surface ADB reverse tunnel active
                            [Timer]
                            OnBootSec=10s
                            OnUnitActiveSec=5s
                            [Install]
                            WantedBy=timers.target
                            EOF
                            systemctl --user daemon-reload
                            systemctl --user enable --now surface-adb-bridge.timer
                            ~/.local/bin/surface-adb-bridge
                        """.trimIndent()
                        runAdminAction("ADB-Kabel-Bridge einrichten", script, useSudo = false)
                    },
                    onOpenTetherSettings = {
                        try {
                            val i = Intent().apply {
                                setClassName("com.android.settings", "com.android.settings.TetherSettings")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(i)
                        } catch (_: Throwable) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Throwable) {
                                statusMsg = "Tethering-Einstellungen konnten nicht direkt geöffnet werden"
                            }
                        }
                    },
                    onOpenDevSettings = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Throwable) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Throwable) {
                                statusMsg = "Entwickleroptionen konnten nicht geöffnet werden"
                            }
                        }
                    },
                    onSaveConfig = { newCfg ->
                        config = newCfg
                        saveConfig(prefs, newCfg)
                        ssh.disconnect()
                        statusMsg = "Gespeichert: ${newCfg.user}@${newCfg.host} — verbinde..."
                        refreshAll()
                    },
                    onImportSshKey = {
                        keyPicker.launch(arrayOf("*/*"))
                    },
                    onRefresh = {
                        statusMsg = "Aktualisiere..."
                        refreshAll()
                    }
                )

                "menu" -> MenuTab(
                    menuResult = menuResult,
                    menuQuery = menuQuery,
                    menuMsg = menuMsg,
                    showPreview = showPreview,
                    previewBytes = previewBytes,
                    onQueryChange = { q ->
                        menuQuery = q
                        refreshMenu(menuParent, q)
                    },
                    onBack = {
                        if (menuQuery.isNotBlank()) {
                            menuQuery = ""
                            scope.launch {
                                ssh.runOmarchyAction(config, "summon", menuParent)
                                refreshMenu(menuParent, "")
                            }
                        } else {
                            val nextP = menuResult.up.ifBlank { "root" }
                            menuParent = nextP
                            scope.launch {
                                ssh.runOmarchyAction(config, "summon", nextP)
                                refreshMenu(nextP, "")
                            }
                        }
                    },
                    onTogglePreview = {
                        showPreview = !showPreview
                        if (showPreview) {
                            scope.launch {
                                menuMsg = "Lade Live-Vorschau..."
                                previewBytes = ssh.captureScreenshot(config)
                                menuMsg = if (previewBytes != null) "Live-Vorschau aktualisiert" else "Vorschau fehlgeschlagen"
                            }
                        }
                    },
                    onRefreshPreview = {
                        scope.launch {
                            menuMsg = "Aktualisiere Vorschau..."
                            previewBytes = ssh.captureScreenshot(config)
                            menuMsg = if (previewBytes != null) "Live-Vorschau aktualisiert" else "Vorschau fehlgeschlagen"
                        }
                    },
                    onToggleSuperSpace = {
                        scope.launch {
                            menuMsg = "Omarchy-Menü auf dem Surface umgeschaltet"
                            ssh.runOmarchyAction(config, "menu", "root")
                        }
                    },
                    onItemTap = { item ->
                        scope.launch {
                            when {
                                item.kind == "menu" -> {
                                    menuQuery = ""
                                    menuParent = item.id
                                    menuMsg = item.label
                                    ssh.runOmarchyAction(config, "summon", item.id)
                                    refreshMenu(item.id, "")
                                }
                                item.kind == "link" && item.target.isNotBlank() -> {
                                    menuQuery = ""
                                    menuParent = item.target
                                    menuMsg = item.label
                                    ssh.runOmarchyAction(config, "summon", item.target)
                                    refreshMenu(item.target, "")
                                }
                                item.action.isNotBlank() -> {
                                    menuMsg = "Starte: ${item.label}"
                                    ssh.runOmarchyMenuItem(config, item.action)
                                }
                            }
                        }
                    }
                )

                "pad" -> PadTab(
                    padMode = padMode,
                    padEnabled = padEnabled,
                    padSens = padSens,
                    magicSens = magicSens,
                    gameSens = gameSens,
                    onPadModeChange = { nextMode ->
                        padMode = nextMode
                        prefs.edit().putString("padMode", nextMode).apply()
                    },
                    onTogglePad = {
                        padEnabled = !padEnabled
                        padAccX = 0f
                        padAccY = 0f
                        prefs.edit().putBoolean("padEnabled", padEnabled).apply()
                        if (!padEnabled) {
                            scope.launch { ssh.sendInput(config, "/release_all", JSONObject()) }
                        }
                    },
                    onSensChange = {
                        padSens = it
                        prefs.edit().putInt("padSens", it).apply()
                    },
                    onMagicSensChange = {
                        magicSens = it
                        prefs.edit().putInt("magicSens", it).apply()
                    },
                    onGameSensChange = {
                        gameSens = it
                        prefs.edit().putInt("gameSens", it).apply()
                    },
                    onMoveDelta = { dx, dy ->
                        padAccX += dx
                        padAccY += dy
                        pumpPadMoves()
                    },
                    onClick = { btn ->
                        scope.launch { ssh.sendInput(config, "/click", JSONObject().put("button", btn)) }
                    },
                    onScroll = { dy ->
                        scope.launch { ssh.sendInput(config, "/scroll", JSONObject().put("dy", dy)) }
                    },
                    onTypeText = { text, enter ->
                        scope.launch {
                            ssh.sendInput(config, "/type", JSONObject().put("text", text))
                            if (enter) ssh.sendInput(config, "/key", JSONObject().put("key", "Return"))
                        }
                    },
                    onKey = { key ->
                        scope.launch { ssh.sendInput(config, "/key", JSONObject().put("key", key)) }
                    },
                    onMouseBtn = { btn, down ->
                        scope.launch { ssh.sendInput(config, "/btn", JSONObject().put("button", btn).put("down", down)) }
                    },
                    onGameKey = { key, down ->
                        scope.launch { ssh.sendInput(config, "/gkey", JSONObject().put("key", key).put("down", down)) }
                    },
                    onGameTap = { key ->
                        scope.launch { ssh.sendInput(config, "/gkey", JSONObject().put("key", key).put("tap", true)) }
                    },
                    onReleaseAll = {
                        scope.launch { ssh.sendInput(config, "/release_all", JSONObject()) }
                    },
                    onNunchuk = { sx, sy, tx, ty, c, z, shake ->
                        scope.launch {
                            val obj = JSONObject()
                            if (sx != null) obj.put("sx", sx.toDouble())
                            if (sy != null) obj.put("sy", sy.toDouble())
                            if (tx != null) obj.put("tx", tx.toDouble())
                            if (ty != null) obj.put("ty", ty.toDouble())
                            if (c != null) obj.put("c", c)
                            if (z != null) obj.put("z", z)
                            if (shake) obj.put("shake", true)
                            ssh.sendInput(config, "/nunchuk", obj)
                        }
                    }
                )

                "live" -> RemoteLiveTab(
                    connectionEnabled = connectionEnabled,
                    settings = liveSettings,
                    isFullscreen = liveFullscreen,
                    topMinimized = liveTopMin,
                    bottomMinimized = liveBottomMin,
                    frameBytes = liveFrameBytes,
                    screenDims = screenDims,
                    liveMsg = liveMsg,
                    audioMsg = audioMsg,
                    vibeDraft = liveVibeDraft,
                    vibeTarget = liveVibeTarget,
                    vibeRunning = liveVibeRunning,
                    vibeLastOutput = liveVibeOutput,
                    authPrompt = authPrompt,
                    hasSavedSudoPassword = config.effectiveSudoPassword.isNotEmpty(),
                    onEnableConnection = { setConnectionEnabled(true) },
                    onSettingsChange = { updated ->
                        liveSettings = updated
                        saveLiveSettings(prefs, updated)
                    },
                    onToggleFullscreen = {
                        liveFullscreen = !liveFullscreen
                    },
                    onToggleTopMinimized = {
                        liveTopMin = !liveTopMin
                        prefs.edit().putBoolean("liveTopMin", liveTopMin).apply()
                    },
                    onToggleBottomMinimized = {
                        liveBottomMin = !liveBottomMin
                        prefs.edit().putBoolean("liveBottomMin", liveBottomMin).apply()
                    },
                    onRefreshOnce = {
                        if (!connectionEnabled) {
                            liveMsg = "Verbindung & Streaming sind ausgeschaltet"
                        } else {
                            scope.launch {
                                liveMsg = "Lade Standbild..."
                                screenDims = ssh.fetchScreenDimensions(config)
                                val (scale, qual) = liveQualityParams(liveSettings.quality)
                                val f = ssh.captureLiveFrame(config, scale, qual)
                                if (f != null && connectionEnabled) {
                                    liveFrameBytes = f
                                    liveMsg = "Standbild aktualisiert (${screenDims.width}x${screenDims.height})"
                                } else if (connectionEnabled) {
                                    liveMsg = "Bild konnte nicht geladen werden"
                                }
                            }
                        }
                    },
                    onMoveMouseDelta = { dx, dy ->
                        if (connectionEnabled) {
                            padAccX += dx
                            padAccY += dy
                            pumpPadMoves()
                        }
                    },
                    onClickAtCursor = { button ->
                        if (!connectionEnabled) {
                            liveMsg = "Verbindung & Streaming sind ausgeschaltet"
                        } else {
                            scope.launch {
                                ssh.sendInput(config, "/click", JSONObject().put("button", button))
                                liveMsg = "Maus-Klick ($button)"
                                if (liveSettings.mode == "still" && connectionEnabled) {
                                    delay(220)
                                    val (scale, qual) = liveQualityParams(liveSettings.quality)
                                    ssh.captureLiveFrame(config, scale, qual)?.let { if (connectionEnabled) liveFrameBytes = it }
                                }
                            }
                        }
                    },
                    onTapScreen = { x, y, button ->
                        if (!connectionEnabled) {
                            liveMsg = "Verbindung & Streaming sind ausgeschaltet"
                        } else {
                            scope.launch {
                                liveMsg = "Touch ($button) bei $x, $y"
                                ssh.tapAtScreenPoint(config, x, y, button)
                                if (liveSettings.mode == "still" && connectionEnabled) {
                                    delay(220)
                                    val (scale, qual) = liveQualityParams(liveSettings.quality)
                                    ssh.captureLiveFrame(config, scale, qual)?.let { if (connectionEnabled) liveFrameBytes = it }
                                }
                            }
                        }
                    },
                    onQuickAction = { act ->
                        if (!connectionEnabled) {
                            liveMsg = "Verbindung & Streaming sind ausgeschaltet"
                        } else {
                            scope.launch {
                                val ok = ssh.runQuickDesktopAction(config, act)
                                liveMsg = if (ok) "Aktion ausgeführt: $act" else "Aktion fehlgeschlagen: $act"
                            }
                        }
                    },
                    onVibeDraftChange = { liveVibeDraft = it },
                    onVibeTargetChange = { nextT ->
                        liveVibeTarget = nextT
                        prefs.edit().putString("liveVibeTarget", nextT).apply()
                    },
                    onVibeVoiceClick = {
                        voiceDestination = "live"
                        try {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMAN.toLanguageTag())
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Remote Live / Antigravity sprechen...")
                            }
                            voiceLauncher.launch(intent)
                        } catch (_: Throwable) {
                            liveVibeOutput = "Keine Android-Spracherkennung gefunden."
                        }
                    },
                    onVibeSubmit = { text ->
                        if (!connectionEnabled) {
                            liveVibeOutput = "Verbindung & Streaming sind ausgeschaltet"
                        } else {
                            scope.launch {
                                when (liveVibeTarget) {
                                    "agy" -> {
                                        liveVibeRunning = true
                                        if (agentTarget == "surface") {
                                            liveVibeOutput = "Öffne Antigravity CLI auf Surface..."
                                            terminalOutput += "\n[agy CLI @ Surface] $text\n"
                                            val res = ssh.launchAgentCliOnSurface(config, "agy", text)
                                            liveVibeOutput = if (res.exitCode == 0) {
                                                "Antigravity CLI auf Surface geöffnet"
                                            } else {
                                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                                "Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                            }
                                        } else {
                                            liveVibeOutput = "Antigravity arbeitet..."
                                            terminalOutput += "\n[agy @ Live] $text\n"
                                            val full = "export PATH=\"\$HOME/.local/state/omarchy/agent-accounts/bin:\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH\"; agy -p ${ssh.shQuote(text)}"
                                            val res = ssh.exec(config, full, timeoutMs = 120000)
                                            val combined = (res.stdout.ifBlank { res.stderr }).trim()
                                            if (combined.isNotBlank()) terminalOutput += "$combined\n"
                                            liveVibeOutput = combined.lines().lastOrNull()?.take(140) ?: "Antigravity fertig (Exit ${res.exitCode})"
                                        }
                                        liveVibeRunning = false
                                    }
                                    "ssh" -> {
                                        liveVibeRunning = true
                                        liveVibeOutput = "Führe Befehl aus..."
                                        terminalOutput += "\n$ $text\n"
                                        val res = ssh.exec(config, text, timeoutMs = 30000)
                                        val combined = (res.stdout.ifBlank { res.stderr }).trim()
                                        if (combined.isNotBlank()) terminalOutput += "$combined\n"
                                        liveVibeOutput = combined.lines().lastOrNull()?.take(140) ?: "Fertig (Exit ${res.exitCode})"
                                        liveVibeRunning = false
                                    }
                                    else -> {
                                        ssh.sendInput(config, "/type", JSONObject().put("text", text))
                                        ssh.sendInput(config, "/key", JSONObject().put("key", "Return"))
                                        liveVibeOutput = "Eingetippt: $text"
                                    }
                                }
                            }
                        }
                    },
                    onOpenManualAuth = {
                        authPrompt = AuthPromptInfo(
                            address = "manual_${System.currentTimeMillis()}",
                            title = "Passwort direkt in die aktive Linux-Abfrage senden",
                            appClass = "manual"
                        )
                    },
                    onSendAuthPassword = { pw ->
                        val addr = authPrompt?.address.orEmpty()
                        dismissedAuthAddr = addr
                        authPrompt = null
                        scope.launch {
                            ssh.sendInput(config, "/type", JSONObject().put("text", pw))
                            ssh.sendInput(config, "/key", JSONObject().put("key", "Return"))
                            liveMsg = "Admin-Passwort gesendet"
                        }
                    },
                    onSendSavedSudoPassword = {
                        val saved = config.effectiveSudoPassword
                        val addr = authPrompt?.address.orEmpty()
                        dismissedAuthAddr = addr
                        authPrompt = null
                        if (saved.isNotEmpty()) {
                            scope.launch {
                                ssh.sendInput(config, "/type", JSONObject().put("text", saved))
                                ssh.sendInput(config, "/key", JSONObject().put("key", "Return"))
                                liveMsg = "Gespeichertes Sudo-Passwort gesendet"
                            }
                        }
                    },
                    onDismissAuth = {
                        dismissedAuthAddr = authPrompt?.address.orEmpty()
                        authPrompt = null
                    }
                )

                "files" -> FilesTab(
                    volumes = allVolumes,
                    activeVolume = activeVolume,
                    hasLocalStoragePerm = hasLocalStoragePerm,
                    filesResult = filesResult,
                    currentDir = currentFileDir,
                    fileMsg = fileMsg,
                    sshUser = config.user,
                    clipboard = fileClipboard,
                    isBusy = fileBusy,
                    transferProgress = fileTransferProgress,
                    transferLabel = fileTransferLabel,
                    textEditorEntry = textEditorEntry,
                    textEditorContent = textEditorContent,
                    imagePreviewEntry = imagePreviewEntry,
                    imagePreviewBytes = imagePreviewBytes,
                    imagePreviewLoading = imagePreviewLoading,
                    videoStreamEntry = videoStreamEntry,
                    videoStreamUrl = videoStreamUrl,
                    videoStreamMime = videoStreamMime,
                    audioStreamEntry = audioStreamEntry,
                    audioStreamUrl = audioStreamUrl,
                    audioStreamMime = audioStreamMime,
                    onSelectVolume = { nextVol ->
                        activeVolumeId = nextVol.id
                        prefs.edit().putString("activeVolumeId", nextVol.id).apply()
                        val targetDir = if (nextVol.isRemote) {
                            remoteDir
                        } else {
                            localDirs[nextVol.id] ?: nextVol.rootPath
                        }
                        refreshFiles(targetDir, nextVol)
                    },
                    onRequestStoragePermission = {
                        LocalFileManager.openAllFilesPermissionSettings(context)
                    },
                    onNavigate = { nextDir ->
                        if (activeVolume.isRemote) {
                            remoteDir = nextDir
                            prefs.edit().putString("remoteDir", nextDir).apply()
                        } else {
                            localDirs = localDirs + (activeVolume.id to nextDir)
                        }
                        refreshFiles(nextDir, activeVolume)
                    },
                    onRefresh = {
                        localVolumes = LocalFileManager.listLocalVolumes(context)
                        hasLocalStoragePerm = LocalFileManager.hasAllFilesPermission(context)
                        refreshFiles(currentFileDir, activeVolume)
                    },
                    onUploadClick = {
                        uploadPicker.launch(arrayOf("*/*"))
                    },
                    onQuickTransferToOther = { items ->
                        scope.launch {
                            if (activeVolume.isRemote) {
                                // Surface -> Handy (last active local folder or Download/Surface4Touch)
                                if (!LocalFileManager.hasAllFilesPermission(context)) {
                                    fileMsg = "Bitte zuerst Dateizugriff für Handy erlauben"
                                    LocalFileManager.openAllFilesPermissionSettings(context)
                                    return@launch
                                }
                                val phoneVol = localVolumes.firstOrNull()
                                val targetLocal = phoneVol?.id?.let { localDirs[it] }
                                    ?: "${phoneVol?.rootPath ?: "/storage/emulated/0"}/Download/Surface4Touch"
                                fileBusy = true
                                fileTransferProgress = 0f
                                fileTransferLabel = "Starte Download..."
                                val res = ssh.downloadRemoteEntriesToLocal(config, items, targetLocal) { p, lbl ->
                                    fileTransferProgress = p
                                    fileTransferLabel = lbl
                                }
                                fileTransferProgress = null
                                fileTransferLabel = ""
                                fileBusy = false
                                fileMsg = if (res.isSuccess) {
                                    "Aufs Handy kopiert (${res.getOrDefault(items.size)}): $targetLocal"
                                } else {
                                    "Transfer-Fehler: ${res.exceptionOrNull()?.message}"
                                }
                            } else {
                                // Handy/SD -> Surface (current remoteDir)
                                if (!connectionEnabled) {
                                    fileMsg = "Verbindung & Streaming sind ausgeschaltet"
                                    return@launch
                                }
                                if (!hasCredentials(config)) {
                                    fileMsg = "Bitte zuerst unter Status den SSH-Login speichern"
                                    return@launch
                                }
                                fileBusy = true
                                fileTransferProgress = 0f
                                fileTransferLabel = "Starte Upload..."
                                val res = ssh.uploadLocalEntriesToRemote(config, items.map { it.path }, remoteDir) { p, lbl ->
                                    fileTransferProgress = p
                                    fileTransferLabel = lbl
                                }
                                fileTransferProgress = null
                                fileTransferLabel = ""
                                fileBusy = false
                                fileMsg = if (res.isSuccess) {
                                    "Aufs Surface gesendet (${res.getOrDefault(items.size)}): $remoteDir"
                                } else {
                                    "Upload-Fehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onDownloadFile = { entry: RemoteFileEntry ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Lade ${entry.name} herunter..."
                            val res = saveRemoteFileToDownloads(context, ssh, config, entry)
                            fileBusy = false
                            fileMsg = if (res.isSuccess) {
                                "Gespeichert in Downloads/Surface4Touch/${entry.name}"
                            } else {
                                "Download-Fehler: ${res.exceptionOrNull()?.message}"
                            }
                        }
                    },
                    onCopyItems = { items ->
                        fileClipboard = FileClipboard(FileClipboardMode.COPY, items, fromRemote = activeVolume.isRemote)
                        val src = if (activeVolume.isRemote) "Surface" else activeVolume.label
                        fileMsg = if (items.size == 1) {
                            "${items.first().name} ($src) zum Kopieren vorgemerkt — Ziel-Laufwerk/Ordner öffnen und einfügen"
                        } else {
                            "${items.size} Einträge ($src) zum Kopieren vorgemerkt — Ziel-Laufwerk/Ordner öffnen und einfügen"
                        }
                    },
                    onMoveItems = { items ->
                        fileClipboard = FileClipboard(FileClipboardMode.MOVE, items, fromRemote = activeVolume.isRemote)
                        val src = if (activeVolume.isRemote) "Surface" else activeVolume.label
                        fileMsg = if (items.size == 1) {
                            "${items.first().name} ($src) zum Verschieben vorgemerkt — Ziel-Laufwerk/Ordner öffnen und einfügen"
                        } else {
                            "${items.size} Einträge ($src) zum Verschieben vorgemerkt — Ziel-Laufwerk/Ordner öffnen und einfügen"
                        }
                    },
                    onPasteHere = {
                        val cb = fileClipboard
                        if (cb != null) {
                            scope.launch {
                                fileBusy = true
                                val sources = cb.items.map { it.path }
                                val isMove = cb.mode == FileClipboardMode.MOVE
                                val verb = if (isMove) "Verschoben" else "Kopiert"
                                when {
                                    cb.fromRemote && activeVolume.isRemote -> {
                                        fileMsg = if (isMove) "Verschiebe nach $remoteDir..." else "Kopiere nach $remoteDir..."
                                        val res = if (isMove) {
                                            ssh.moveRemoteEntries(config, sources, remoteDir)
                                        } else {
                                            ssh.copyRemoteEntries(config, sources, remoteDir)
                                        }
                                        if (res.exitCode == 0) {
                                            if (isMove) fileClipboard = null
                                            fileMsg = "$verb: ${cb.items.size} Eintrag/Einträge nach $remoteDir"
                                            refreshFiles(remoteDir, activeVolume)
                                        } else {
                                            val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                            fileMsg = "Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                        }
                                    }
                                    !cb.fromRemote && !activeVolume.isRemote -> {
                                        fileTransferProgress = 0f
                                        fileTransferLabel = if (isMove) "Verschiebe..." else "Kopiere..."
                                        val res = LocalFileManager.copyOrMoveLocal(sources, currentFileDir, isMove) { p, lbl ->
                                            fileTransferProgress = p
                                            fileTransferLabel = lbl
                                        }
                                        fileTransferProgress = null
                                        fileTransferLabel = ""
                                        if (res.isSuccess) {
                                            if (isMove) fileClipboard = null
                                            fileMsg = "$verb: ${cb.items.size} Eintrag/Einträge nach $currentFileDir"
                                            refreshFiles(currentFileDir, activeVolume)
                                        } else {
                                            fileMsg = "Fehler: ${res.exceptionOrNull()?.message}"
                                        }
                                    }
                                    !cb.fromRemote && activeVolume.isRemote -> {
                                        if (!connectionEnabled) {
                                            fileMsg = "Verbindung & Streaming sind ausgeschaltet"
                                        } else {
                                            fileTransferProgress = 0f
                                            fileTransferLabel = "Sende aufs Surface..."
                                            val res = ssh.uploadLocalEntriesToRemote(config, sources, remoteDir) { p, lbl ->
                                                fileTransferProgress = p
                                                fileTransferLabel = lbl
                                            }
                                            fileTransferProgress = null
                                            fileTransferLabel = ""
                                            if (res.isSuccess) {
                                                if (isMove) {
                                                    LocalFileManager.deleteLocal(sources)
                                                    fileClipboard = null
                                                }
                                                fileMsg = "$verb aufs Surface: ${cb.items.size} Eintrag/Einträge"
                                                refreshFiles(remoteDir, activeVolume)
                                            } else {
                                                fileMsg = "Upload-Fehler: ${res.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                    else -> {
                                        // cb.fromRemote && !activeVolume.isRemote (Surface -> Handy / SD-Karte)
                                        if (!connectionEnabled) {
                                            fileMsg = "Verbindung & Streaming sind ausgeschaltet"
                                        } else {
                                            fileTransferProgress = 0f
                                            fileTransferLabel = "Lade vom Surface..."
                                            val res = ssh.downloadRemoteEntriesToLocal(config, cb.items, currentFileDir) { p, lbl ->
                                                fileTransferProgress = p
                                                fileTransferLabel = lbl
                                            }
                                            fileTransferProgress = null
                                            fileTransferLabel = ""
                                            if (res.isSuccess) {
                                                if (isMove) {
                                                    ssh.deleteRemoteEntries(config, sources)
                                                    fileClipboard = null
                                                }
                                                fileMsg = "$verb auf ${activeVolume.label}: ${cb.items.size} Eintrag/Einträge"
                                                refreshFiles(currentFileDir, activeVolume)
                                            } else {
                                                fileMsg = "Download-Fehler: ${res.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                }
                                fileBusy = false
                            }
                        }
                    },
                    onClearClipboard = {
                        fileClipboard = null
                        fileMsg = "Zwischenablage geleert"
                    },
                    onRenameItem = { entry, newName ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Benenne ${entry.name} um..."
                            if (activeVolume.isRemote) {
                                val res = ssh.renameRemoteEntry(config, entry.path, newName)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    fileMsg = "Umbenannt in $newName"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "Umbenennen fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.renameLocal(entry.path, newName)
                                fileBusy = false
                                if (res.isSuccess) {
                                    fileMsg = "Umbenannt in $newName"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "Umbenennen fehlgeschlagen: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onDeleteItems = { items ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Lösche ${items.size} Eintrag/Einträge..."
                            if (activeVolume.isRemote) {
                                val res = ssh.deleteRemoteEntries(config, items.map { it.path })
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    fileMsg = "Gelöscht: ${items.size} Eintrag/Einträge"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "Löschen fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.deleteLocal(items.map { it.path })
                                fileBusy = false
                                if (res.isSuccess) {
                                    fileMsg = "Gelöscht: ${items.size} Eintrag/Einträge"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "Löschen fehlgeschlagen: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onCreateFolder = { name ->
                        scope.launch {
                            fileBusy = true
                            if (activeVolume.isRemote) {
                                val res = ssh.createRemoteDir(config, remoteDir, name)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    fileMsg = "Ordner erstellt: $name"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "Ordner-Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.createLocalDir(currentFileDir, name)
                                fileBusy = false
                                if (res.isSuccess) {
                                    fileMsg = "Ordner erstellt: $name"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "Ordner-Fehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onCreateFile = { name ->
                        scope.launch {
                            fileBusy = true
                            if (activeVolume.isRemote) {
                                val res = ssh.createRemoteFile(config, remoteDir, name)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    fileMsg = "Datei erstellt: $name"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "Datei-Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.createLocalFile(currentFileDir, name)
                                fileBusy = false
                                if (res.isSuccess) {
                                    fileMsg = "Datei erstellt: $name"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "Datei-Fehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onOpenTextEditor = { entry ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Öffne ${entry.name}..."
                            if (activeVolume.isRemote) {
                                val res = ssh.readRemoteTextFile(config, entry.path)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    textEditorContent = res.stdout
                                    textEditorEntry = entry
                                    fileMsg = "Geöffnet: ${entry.name}"
                                } else {
                                    fileMsg = "Lesefehler: ${res.stderr.trim().ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.readLocalText(entry.path)
                                fileBusy = false
                                if (res.isSuccess) {
                                    textEditorContent = res.getOrDefault("")
                                    textEditorEntry = entry
                                    fileMsg = "Geöffnet: ${entry.name}"
                                } else {
                                    fileMsg = "Lesefehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onSaveTextEditor = { entry, newContent ->
                        scope.launch {
                            fileBusy = true
                            if (activeVolume.isRemote) {
                                val res = ssh.writeRemoteTextFile(config, entry.path, newContent)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    textEditorEntry = null
                                    fileMsg = "Gespeichert: ${entry.name}"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    fileMsg = "Speicherfehler: ${res.stderr.trim().ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.writeLocalText(entry.path, newContent)
                                fileBusy = false
                                if (res.isSuccess) {
                                    textEditorEntry = null
                                    fileMsg = "Gespeichert: ${entry.name}"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "Speicherfehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onCloseTextEditor = {
                        textEditorEntry = null
                    },
                    onOpenImagePreview = { entry ->
                        imagePreviewEntry = entry
                        imagePreviewBytes = null
                        imagePreviewLoading = true
                        fileMsg = "Streame Bild ${entry.name}..."
                        scope.launch {
                            val res = if (activeVolume.isRemote) {
                                ssh.downloadRemoteBytes(config, entry.path)
                            } else {
                                LocalFileManager.readLocalBytes(entry.path)
                            }
                            if (imagePreviewEntry?.path == entry.path) {
                                imagePreviewLoading = false
                                if (res.isSuccess) {
                                    imagePreviewBytes = res.getOrNull()
                                    fileMsg = "Bild-Stream: ${entry.name}"
                                } else {
                                    fileMsg = "Bild-Fehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onCloseImagePreview = {
                        imagePreviewEntry = null
                        imagePreviewBytes = null
                        imagePreviewLoading = false
                    },
                    onStreamVideo = { entry ->
                        scope.launch {
                            if (activeVolume.isRemote && !connectionEnabled) {
                                fileMsg = "Verbindung & Streaming sind ausgeschaltet"
                                return@launch
                            }
                            fileMsg = "Starte Video-Stream ${entry.name}..."
                            val streamRes = withContext(Dispatchers.IO) {
                                runCatching {
                                    mediaStreamServer.registerStream(
                                        path = entry.path,
                                        fileName = entry.name,
                                        isRemote = activeVolume.isRemote,
                                        config = config,
                                        knownSize = entry.sizeBytes
                                    )
                                }
                            }
                            if (streamRes.isSuccess) {
                                val (url, mime) = streamRes.getOrThrow()
                                audioStreamEntry = null
                                audioStreamUrl = null
                                videoStreamEntry = entry
                                videoStreamUrl = url
                                videoStreamMime = mime
                                fileMsg = "Streame Video: ${entry.name}"
                            } else {
                                fileMsg = "Stream-Fehler: ${streamRes.exceptionOrNull()?.message}"
                            }
                        }
                    },
                    onOpenVideoExternal = { url, mime ->
                        try {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(url), mime)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(Intent.createChooser(intent, "Medien streamen mit"))
                            videoStreamEntry = null
                            videoStreamUrl = null
                            audioStreamEntry = null
                            audioStreamUrl = null
                        } catch (e: Exception) {
                            fileMsg = "Kein externer Medien-Player gefunden: ${e.message}"
                        }
                    },
                    onCloseVideoStream = {
                        videoStreamEntry = null
                        videoStreamUrl = null
                    },
                    onStreamAudio = { entry ->
                        scope.launch {
                            if (activeVolume.isRemote && !connectionEnabled) {
                                fileMsg = "Verbindung & Streaming sind ausgeschaltet"
                                return@launch
                            }
                            fileMsg = "Starte Audio-Stream ${entry.name}..."
                            val streamRes = withContext(Dispatchers.IO) {
                                runCatching {
                                    mediaStreamServer.registerStream(
                                        path = entry.path,
                                        fileName = entry.name,
                                        isRemote = activeVolume.isRemote,
                                        config = config,
                                        knownSize = entry.sizeBytes
                                    )
                                }
                            }
                            if (streamRes.isSuccess) {
                                val (url, mime) = streamRes.getOrThrow()
                                videoStreamEntry = null
                                videoStreamUrl = null
                                audioStreamEntry = entry
                                audioStreamUrl = url
                                audioStreamMime = mime
                                fileMsg = "Streame Audio: ${entry.name}"
                            } else {
                                fileMsg = "Audio-Stream-Fehler: ${streamRes.exceptionOrNull()?.message}"
                            }
                        }
                    },
                    onCloseAudioStream = {
                        audioStreamEntry = null
                        audioStreamUrl = null
                    },
                    onExtractArchive = { entry ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Entpacke ${entry.name}..."
                            if (activeVolume.isRemote) {
                                val res = ssh.extractRemoteArchive(config, entry.path, remoteDir)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    fileMsg = "Entpackt: ${entry.name}"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "Entpacken fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.extractLocalZip(entry.path, currentFileDir)
                                fileBusy = false
                                if (res.isSuccess) {
                                    fileMsg = "Entpackt: ${entry.name}"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "Entpacken fehlgeschlagen: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onCompressItems = { items, zipName ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Erstelle ZIP $zipName..."
                            if (activeVolume.isRemote) {
                                val res = ssh.compressRemoteEntries(config, items.map { it.path }, remoteDir, zipName)
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    val created = res.stdout.trim().ifBlank { zipName }
                                    fileMsg = "ZIP erstellt: $created"
                                    refreshFiles(remoteDir, activeVolume)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "ZIP-Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
                            } else {
                                val res = LocalFileManager.compressLocal(items.map { it.path }, currentFileDir, zipName)
                                fileBusy = false
                                if (res.isSuccess) {
                                    fileMsg = "ZIP erstellt: ${res.getOrDefault(zipName)}"
                                    refreshFiles(currentFileDir, activeVolume)
                                } else {
                                    fileMsg = "ZIP-Fehler: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        }
                    },
                    onOpenOnSurface = { entry ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Öffne ${entry.name} auf dem Surface..."
                            val res = ssh.openOnSurface(config, entry.path)
                            fileBusy = false
                            fileMsg = if (res.exitCode == 0) {
                                "Auf dem Surface geöffnet: ${entry.name}"
                            } else {
                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                "Öffnen fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onExecuteOnSurface = { entry ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = if (entry.isDir) {
                                "Öffne Terminal in ${entry.name} auf dem Surface..."
                            } else {
                                "Führe ${entry.name} auf dem Surface aus..."
                            }
                            val res = ssh.executeOnSurface(config, entry.path, entry.isDir)
                            fileBusy = false
                            fileMsg = if (res.exitCode == 0) {
                                if (entry.isDir) {
                                    "Surface-Terminal geöffnet in ${entry.name}"
                                } else {
                                    "Auf dem Surface gestartet: ${entry.name}"
                                }
                            } else {
                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                "Ausführen fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onOpenLocally = { entry ->
                        val res = LocalFileManager.openLocalFile(context, entry.path)
                        fileMsg = if (res.isSuccess) {
                            "Geöffnet: ${entry.name}"
                        } else {
                            "Öffnen fehlgeschlagen: ${res.exceptionOrNull()?.message}"
                        }
                    }
                )

                "term" -> TermTab(
                    terminalOutput = terminalOutput,
                    agentName = agentName,
                    agentTarget = agentTarget,
                    vibeMode = vibeMode,
                    promptDraft = vibePromptDraft,
                    isRunning = termRunning,
                    onPromptDraftChange = { vibePromptDraft = it },
                    onVibeModeChange = { nextMode ->
                        vibeMode = nextMode
                        prefs.edit().putString("vibeMode", nextMode).apply()
                    },
                    onSelectAgent = {
                        agentName = it
                        prefs.edit().putString("agentName", it).apply()
                    },
                    onAgentTargetChange = { nextTarget ->
                        agentTarget = nextTarget
                        prefs.edit().putString("agentTarget", nextTarget).apply()
                    },
                    onVoiceInputClick = {
                        voiceDestination = "term"
                        try {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMAN.toLanguageTag())
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Vibe Term Prompt für Omarchy sprechen...")
                            }
                            voiceLauncher.launch(intent)
                        } catch (_: Throwable) {
                            terminalOutput += "\n[Hinweis] Keine Android-Spracherkennung gefunden.\n"
                        }
                    },
                    onSubmitVibePrompt = { inputText ->
                        if (!connectionEnabled) {
                            terminalOutput += "\n[Hinweis] Verbindung & Streaming sind ausgeschaltet (im Status-Tab einschalten).\n"
                        } else {
                            scope.launch {
                                when (vibeMode) {
                                    "live" -> {
                                        terminalOutput += "\n[Live -> Omarchy] $inputText\n"
                                        val okType = ssh.sendInput(config, "/type", JSONObject().put("text", inputText))
                                        val okRet = ssh.sendInput(config, "/key", JSONObject().put("key", "Return"))
                                        terminalOutput += if (okType && okRet) "✓ Direkt ins aktive Omarchy-Fenster gesendet.\n" else "[Fehler] Input-Daemon nicht erreichbar.\n"
                                    }
                                    "shell" -> {
                                        termRunning = true
                                        terminalOutput += "\n$ $inputText\n"
                                        val res = ssh.exec(config, inputText, timeoutMs = 30000)
                                        if (res.stdout.isNotBlank()) terminalOutput += res.stdout
                                        if (res.stderr.isNotBlank()) terminalOutput += "\n[stderr] ${res.stderr}"
                                        if (res.stdout.isBlank() && res.stderr.isBlank()) terminalOutput += "(Exit ${res.exitCode})\n"
                                        termRunning = false
                                    }
                                    else -> {
                                        termRunning = true
                                        if (agentTarget == "surface") {
                                            val label = when (agentName) {
                                                "claude" -> "Claude CLI"
                                                "opencode" -> "OpenCode CLI"
                                                else -> "Antigravity CLI"
                                            }
                                            terminalOutput += if (inputText.isNotBlank()) {
                                                "\n[$label @ Surface] $inputText\n"
                                            } else {
                                                "\n[$label @ Surface] Öffne interaktives Terminal...\n"
                                            }
                                            val res = ssh.launchAgentCliOnSurface(config, agentName, inputText)
                                            terminalOutput += if (res.exitCode == 0) {
                                                "✓ $label im Terminal auf dem Surface geöffnet.\n"
                                            } else {
                                                "[Fehler] ${(res.stderr.ifBlank { res.stdout }).trim().ifBlank { "Exit ${res.exitCode}" }}\n"
                                            }
                                        } else {
                                            terminalOutput += "\n[$agentName @ Omarchy] $inputText\n"
                                            val agentCmd = when (agentName) {
                                                "claude" -> "claude -p ${ssh.shQuote(inputText)}"
                                                "opencode" -> "opencode run ${ssh.shQuote(inputText)}"
                                                else -> "agy -p ${ssh.shQuote(inputText)}"
                                            }
                                            val full = "export PATH=\"\$HOME/.local/state/omarchy/agent-accounts/bin:\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH\"; $agentCmd"
                                            val res = ssh.exec(config, full, timeoutMs = 120000)
                                            if (res.stdout.isNotBlank()) terminalOutput += res.stdout + "\n"
                                            if (res.stderr.isNotBlank()) terminalOutput += "[stderr] ${res.stderr}\n"
                                        }
                                        termRunning = false
                                    }
                                }
                            }
                        }
                    },
                    onRunShellCommand = { cmd ->
                        if (!connectionEnabled) {
                            terminalOutput += "\n[Hinweis] Verbindung & Streaming sind ausgeschaltet (im Status-Tab einschalten).\n"
                        } else {
                            scope.launch {
                                termRunning = true
                                terminalOutput += "\n$ $cmd\n"
                                val res = ssh.exec(config, cmd, timeoutMs = 30000)
                                if (res.stdout.isNotBlank()) terminalOutput += res.stdout
                                if (res.stderr.isNotBlank()) terminalOutput += "\n[stderr] ${res.stderr}"
                                if (res.stdout.isBlank() && res.stderr.isBlank()) terminalOutput += "(Exit ${res.exitCode})\n"
                                termRunning = false
                            }
                        }
                    },
                    onOpenSurfaceTerminal = {
                        if (!connectionEnabled) {
                            terminalOutput += "\n[Hinweis] Verbindung & Streaming sind ausgeschaltet (im Status-Tab einschalten).\n"
                        } else {
                            scope.launch {
                                val ok = ssh.runQuickDesktopAction(config, "terminal")
                                terminalOutput += if (ok) "\n✓ Terminal auf dem Surface geöffnet.\n" else "\n[Fehler] Surface-Terminal konnte nicht geöffnet werden.\n"
                            }
                        }
                    },
                    onClearOutput = { terminalOutput = "" }
                )
            }
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || hasNotificationPerm(context)
    }
    val legacyStoragePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasLocalStoragePerm = LocalFileManager.hasAllFilesPermission(context)
        localVolumes = LocalFileManager.listLocalVolumes(context)
    }

    fun requestNotifPerm() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestBatteryPerm() {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        } catch (_: Throwable) {
            try {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Throwable) {
            }
        }
    }

    fun requestStoragePerm() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            LocalFileManager.openAllFilesPermissionSettings(context)
        } else {
            legacyStoragePermLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    fun requestInstallPerm() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (_: Throwable) {
            }
        }
    }

    val allImportantPermsGranted = hasNotifPerm && batteryUnrestricted && hasLocalStoragePerm && hasInstallPerm
    if (!permSetupDismissed && !allImportantPermsGranted) {
        AlertDialog(
            onDismissRequest = {
                permSetupDismissed = true
                prefs.edit().putBoolean("permSetupDismissed", true).apply()
            },
            containerColor = SurfaceColors.Card,
            titleContentColor = SurfaceColors.Foreground,
            textContentColor = SurfaceColors.Muted,
            title = {
                Text(
                    text = "Wichtige Berechtigungen",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = SurfaceColors.Foreground
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Für Hintergrundbetrieb, Dateimanager, Hinweise und direkte App-Updates benötigt Surface 4 Touch diese Rechte:",
                        fontSize = 13.sp,
                        color = SurfaceColors.Muted
                    )
                    ActionBtn(
                        text = if (hasNotifPerm) "✓ Benachrichtigungen" else "○ Benachrichtigungen erlauben",
                        color = if (hasNotifPerm) SurfaceColors.Green else SurfaceColors.Yellow,
                        modifier = Modifier.fillMaxWidth()
                    ) { if (!hasNotifPerm) requestNotifPerm() }
                    ActionBtn(
                        text = if (batteryUnrestricted) "✓ Akku-Freigabe (Hintergrund)" else "○ Akku-Freigabe erlauben",
                        color = if (batteryUnrestricted) SurfaceColors.Green else SurfaceColors.Yellow,
                        modifier = Modifier.fillMaxWidth()
                    ) { if (!batteryUnrestricted) requestBatteryPerm() }
                    ActionBtn(
                        text = if (hasLocalStoragePerm) "✓ Dateizugriff (Alle Dateien)" else "○ Dateizugriff erlauben",
                        color = if (hasLocalStoragePerm) SurfaceColors.Green else SurfaceColors.Yellow,
                        modifier = Modifier.fillMaxWidth()
                    ) { if (!hasLocalStoragePerm) requestStoragePerm() }
                    ActionBtn(
                        text = if (hasInstallPerm) "✓ App-Updates installieren" else "○ App-Updates erlauben",
                        color = if (hasInstallPerm) SurfaceColors.Green else SurfaceColors.Yellow,
                        modifier = Modifier.fillMaxWidth()
                    ) { if (!hasInstallPerm) requestInstallPerm() }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        when {
                            !hasNotifPerm -> requestNotifPerm()
                            !batteryUnrestricted -> requestBatteryPerm()
                            !hasLocalStoragePerm -> requestStoragePerm()
                            !hasInstallPerm -> requestInstallPerm()
                        }
                    }
                ) {
                    Text("Nächste anfragen", color = SurfaceColors.Accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        permSetupDismissed = true
                        prefs.edit().putBoolean("permSetupDismissed", true).apply()
                    }
                ) {
                    Text("Später", color = SurfaceColors.Muted)
                }
            }
        )
    }
}

private fun hasNotificationPerm(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

private fun hasInstallPackagesPerm(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
}

private suspend fun saveRemoteFileToDownloads(
    context: Context,
    ssh: SshManager,
    cfg: ConnectionConfig,
    entry: RemoteFileEntry
): Result<Unit> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, entry.name)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Surface4Touch")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return Result.failure(IllegalStateException("Download-Ziel konnte nicht erstellt werden"))
        context.contentResolver.openOutputStream(uri)?.use { out ->
            ssh.downloadFile(cfg, entry.path, out)
        } ?: Result.failure(IllegalStateException("Ausgabestream fehlgeschlagen"))
    } else {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Surface4Touch")
        dir.mkdirs()
        val dest = File(dir, entry.name)
        FileOutputStream(dest).use { out ->
            ssh.downloadFile(cfg, entry.path, out)
        }
    }
}

private fun queryFileName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (nameIdx >= 0 && cursor.moveToFirst()) cursor.getString(nameIdx) else null
    }
}

private fun sendBatteryAlert(context: Context, limit: Int, pct: Int) {
    try {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(context, "surface_alerts")
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("Surface Pro 4 Akku")
            .setContentText("Ladeziel von $limit% erreicht ($pct%)")
            .setAutoCancel(true)
            .build()
        mgr.notify(1001, n)
    } catch (_: Throwable) {
    }
}

private fun loadConfig(prefs: android.content.SharedPreferences): ConnectionConfig {
    return ConnectionConfig(
        host = prefs.getString("host", "192.168.178.99") ?: "192.168.178.99",
        wifiHost = prefs.getString("wifiHost", "192.168.178.99") ?: "192.168.178.99",
        sshPort = prefs.getInt("sshPort", 22),
        monitorPort = prefs.getInt("monitorPort", 8799),
        user = prefs.getString("user", "oparchy") ?: "oparchy",
        password = prefs.getString("password", "") ?: "",
        privateKeyPem = prefs.getString("privateKeyPem", "") ?: "",
        sudoPassword = prefs.getString("sudoPassword", "") ?: "",
        useKeyAuth = prefs.getBoolean("useKeyAuth", false),
        connMode = prefs.getString("connMode", "WLAN") ?: "WLAN",
        autoCableConnect = prefs.getBoolean("autoCableConnect", true)
    )
}

private fun saveConfig(prefs: android.content.SharedPreferences, c: ConnectionConfig) {
    prefs.edit()
        .putString("host", c.host)
        .putString("wifiHost", c.wifiHost)
        .putInt("sshPort", c.sshPort)
        .putInt("monitorPort", c.monitorPort)
        .putString("user", c.user)
        .putString("password", c.password)
        .putString("privateKeyPem", c.privateKeyPem)
        .putString("sudoPassword", c.sudoPassword)
        .putBoolean("useKeyAuth", c.useKeyAuth)
        .putString("connMode", c.connMode)
        .putBoolean("autoCableConnect", c.autoCableConnect)
        .apply()
}

private fun loadTouch(prefs: android.content.SharedPreferences): TouchSettings {
    return TouchSettings(
        actThresh = prefs.getInt("actThresh", 24),
        deactThresh = prefs.getInt("deactThresh", 20),
        overshootTenths = prefs.getInt("overshootTenths", 5),
        stabHundredths = prefs.getInt("stabHundredths", 4),
        sizeMaxTenths = prefs.getInt("sizeMaxTenths", 20),
        disableOnPalm = prefs.getBoolean("disableOnPalm", true),
        disableOnStylus = prefs.getBoolean("disableOnStylus", true),
        stylusEnabled = prefs.getBoolean("stylusEnabled", true),
        touchEnabled = prefs.getBoolean("touchEnabled", true)
    )
}

private fun saveTouch(prefs: android.content.SharedPreferences, t: TouchSettings) {
    prefs.edit()
        .putInt("actThresh", t.actThresh)
        .putInt("deactThresh", t.deactThresh)
        .putInt("overshootTenths", t.overshootTenths)
        .putInt("stabHundredths", t.stabHundredths)
        .putInt("sizeMaxTenths", t.sizeMaxTenths)
        .putBoolean("disableOnPalm", t.disableOnPalm)
        .putBoolean("disableOnStylus", t.disableOnStylus)
        .putBoolean("stylusEnabled", t.stylusEnabled)
        .putBoolean("touchEnabled", t.touchEnabled)
        .apply()
}

private fun loadLiveSettings(prefs: android.content.SharedPreferences): LiveStreamSettings {
    return LiveStreamSettings(
        mode = prefs.getString("live_mode", "live") ?: "live",
        speed = prefs.getString("live_speed", "fast") ?: "fast",
        quality = prefs.getString("live_quality", "medium") ?: "medium",
        inputMode = prefs.getString("live_inputMode", "mouse") ?: "mouse",
        audioEnabled = false,
        audioQuality = prefs.getString("live_audioQuality", "normal") ?: "normal",
        audioBuffer = prefs.getString("live_audioBuffer", "normal") ?: "normal",
        muteSurfaceOnAudio = prefs.getBoolean("live_muteSurfaceOnAudio", true)
    )
}

private fun saveLiveSettings(prefs: android.content.SharedPreferences, s: LiveStreamSettings) {
    prefs.edit()
        .putString("live_mode", s.mode)
        .putString("live_speed", s.speed)
        .putString("live_quality", s.quality)
        .putString("live_inputMode", s.inputMode)
        .putString("live_audioQuality", s.audioQuality)
        .putString("live_audioBuffer", s.audioBuffer)
        .putBoolean("live_muteSurfaceOnAudio", s.muteSurfaceOnAudio)
        .apply()
}

private fun liveQualityParams(quality: String): Pair<Float, Int> = when (quality) {
    "low" -> 0.25f to 42
    "high" -> 0.50f to 74
    "ultra" -> 0.68f to 86
    else -> 0.36f to 58
}

private fun liveSpeedIntervalMs(speed: String): Long = when (speed) {
    "eco" -> 1000L
    "medium" -> 330L
    "max" -> 0L
    else -> 150L
}
