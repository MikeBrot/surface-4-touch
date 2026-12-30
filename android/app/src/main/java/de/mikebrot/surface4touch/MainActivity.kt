package de.mikebrot.surface4touch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import de.mikebrot.surface4touch.model.ConnectionConfig
import de.mikebrot.surface4touch.model.DiagData
import de.mikebrot.surface4touch.model.DiscoveredHost
import de.mikebrot.surface4touch.model.FileClipboard
import de.mikebrot.surface4touch.model.FileClipboardMode
import de.mikebrot.surface4touch.model.MonitorStatus
import de.mikebrot.surface4touch.model.OmarchyMenuResult
import de.mikebrot.surface4touch.model.RemoteFileEntry
import de.mikebrot.surface4touch.model.RemoteFilesResult
import de.mikebrot.surface4touch.model.TouchSettings
import de.mikebrot.surface4touch.net.SshManager
import de.mikebrot.surface4touch.ui.ActionBtn
import de.mikebrot.surface4touch.ui.FilesTab
import de.mikebrot.surface4touch.ui.GameTab
import de.mikebrot.surface4touch.ui.MenuTab
import de.mikebrot.surface4touch.ui.PadTab
import de.mikebrot.surface4touch.ui.StatusTab
import de.mikebrot.surface4touch.ui.SurfaceColors
import de.mikebrot.surface4touch.ui.SurfaceTouchTheme
import de.mikebrot.surface4touch.ui.TermTab
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("surface4touch", Context.MODE_PRIVATE) }
    val ssh = remember { SshManager() }
    val appVersion = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Throwable) {
            "?"
        }
    }

    DisposableEffect(Unit) {
        onDispose { ssh.disconnect() }
    }

    var config by remember { mutableStateOf(loadConfig(prefs)) }
    var touch by remember { mutableStateOf(loadTouch(prefs)) }
    var activeTab by remember { mutableStateOf("status") }

    var status by remember { mutableStateOf(MonitorStatus()) }
    var diag by remember { mutableStateOf(DiagData()) }
    var discoveredHosts by remember { mutableStateOf<List<DiscoveredHost>>(emptyList()) }
    var statusMsg by remember { mutableStateOf("Bereit — unter Verbindung SSH-Login eintragen") }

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

    // Pad & Game state (1-in-flight anti-backlog)
    var padEnabled by remember { mutableStateOf(prefs.getBoolean("padEnabled", true)) }
    var padSens by remember { mutableIntStateOf(prefs.getInt("padSens", 4)) }
    var gameSens by remember { mutableIntStateOf(prefs.getInt("gameSens", 4)) }
    var padAccX by remember { mutableFloatStateOf(0f) }
    var padAccY by remember { mutableFloatStateOf(0f) }
    var padSending by remember { mutableStateOf(false) }

    // Files tab state
    var remoteDir by remember { mutableStateOf(prefs.getString("remoteDir", "/home/${config.user}") ?: "/home/${config.user}") }
    var filesResult by remember { mutableStateOf(RemoteFilesResult(dir = remoteDir)) }
    var fileMsg by remember { mutableStateOf("Tippen: Ordner öffnen oder Aktionen · Gedrückt halten: Mehrfachauswahl") }
    var fileClipboard by remember { mutableStateOf<FileClipboard?>(null) }
    var fileBusy by remember { mutableStateOf(false) }
    var textEditorEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var textEditorContent by remember { mutableStateOf("") }

    // Term & Agent tab state
    var agentName by remember { mutableStateOf(prefs.getString("agentName", "agy") ?: "agy") }
    var terminalOutput by remember { mutableStateOf("") }
    var termRunning by remember { mutableStateOf(false) }

    fun hasCredentials(c: ConnectionConfig): Boolean =
        (c.useKeyAuth && c.privateKeyPem.isNotBlank()) || (!c.useKeyAuth && c.password.isNotBlank())

    fun refreshAll() {
        scope.launch {
            val st = ssh.fetchMonitorStatus(config)
            status = st
            if (hasCredentials(config)) {
                val dg = ssh.fetchDiag(config)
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

    fun refreshMenu(parent: String = menuParent, query: String = menuQuery) {
        scope.launch {
            if (!hasCredentials(config)) {
                menuMsg = "Bitte zuerst unter Status den SSH-Login speichern"
                return@launch
            }
            menuResult = ssh.fetchOmarchyMenu(config, parent, query)
        }
    }

    fun refreshFiles(dir: String = remoteDir) {
        scope.launch {
            if (!hasCredentials(config)) {
                fileMsg = "Bitte zuerst unter Status den SSH-Login speichern"
                return@launch
            }
            fileMsg = "Lade $dir..."
            val res = ssh.listRemoteFiles(config, dir)
            filesResult = res
            fileMsg = if (res.ok) "${res.items.size} Einträge in ${res.dir}" else res.error
        }
    }

    fun pumpPadMoves() {
        if (!padEnabled || padSending) return
        if (abs(padAccX) < 3f && abs(padAccY) < 3f) return
        val mx = padAccX.roundToInt()
        val my = padAccY.roundToInt()
        padAccX = 0f
        padAccY = 0f
        padSending = true
        scope.launch {
            ssh.sendInput(config, "/move", JSONObject().put("dx", mx).put("dy", my))
            padSending = false
            if (padEnabled && (activeTab == "pad" || activeTab == "game") && (abs(padAccX) >= 2f || abs(padAccY) >= 2f)) {
                pumpPadMoves()
            }
        }
    }

    // Auto-detect USB cable / ADB / USB-Tethering when plugged in
    DisposableEffect(config.autoCableConnect) {
        if (!config.autoCableConnect) {
            onDispose { }
        } else {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val act = intent?.action ?: return
                    val connected = when (act) {
                        Intent.ACTION_POWER_CONNECTED -> true
                        "android.hardware.usb.action.USB_STATE" -> intent.getBooleanExtra("connected", false)
                        else -> false
                    }
                    if (!connected) return
                    scope.launch {
                        statusMsg = "USB-Kabel erkannt — prüfe ADB-Tunnel & USB-Tethering..."
                        delay(2000)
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

    // Periodic refresh while active
    LaunchedEffect(config) {
        while (true) {
            refreshAll()
            delay(6000)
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
                refreshFiles(remoteDir)
            }
        }
    }

    fun runAdminAction(label: String, script: String, useSudo: Boolean = true) {
        scope.launch {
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top bar with live version badge + 6-Tab Switcher (2 crisp rows of 3)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Surface 4 Touch · v$appVersion",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SurfaceColors.Accent
                )
                Text(
                    text = if (status.online) "${config.connMode} · ${config.host}" else "OFFLINE",
                    fontSize = 11.sp,
                    color = if (status.online) SurfaceColors.Green else SurfaceColors.Muted
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("Status", if (activeTab == "status") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                    activeTab = "status"
                    refreshAll()
                }
                ActionBtn("Supermenü", if (activeTab == "menu") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                    activeTab = "menu"
                    menuMsg = "Supermenü auf dem Surface geöffnet"
                    scope.launch {
                        ssh.runOmarchyAction(config, "summon", menuParent)
                        refreshMenu(menuParent, menuQuery)
                    }
                }
                ActionBtn("Pad", if (activeTab == "pad") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                    activeTab = "pad"
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("Game", if (activeTab == "game") SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                    activeTab = "game"
                }
                ActionBtn("Files", if (activeTab == "files") SurfaceColors.Yellow else SurfaceColors.Muted, Modifier.weight(1f)) {
                    activeTab = "files"
                    refreshFiles(remoteDir)
                }
                ActionBtn("Term", if (activeTab == "term") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                    activeTab = "term"
                }
            }
        }

        // Active Tab Body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeTab) {
                "status" -> StatusTab(
                    appVersion = appVersion,
                    config = config,
                    status = status,
                    diag = diag,
                    touch = touch,
                    statusMsg = statusMsg,
                    discoveredHosts = discoveredHosts,
                    chargeLimit = chargeLimit,
                    chargeAlertOn = chargeAlertOn,
                    cpuMaxPct = cpuMaxPct,
                    autoCoolTemp = autoCoolTemp,
                    autoCoolOn = autoCoolOn,
                    autoGovOn = autoGovOn,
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
                            for u in $(systemctl list-units --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do systemctl restart "${'$'}u"; done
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
                        val epp = if (gov == "powersave") "balance_power" else "balance_performance"
                        runAdminAction(
                            "Governor $gov",
                            "echo $gov | tee /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor >/dev/null && echo $epp | tee /sys/devices/system/cpu/cpu*/cpufreq/energy_performance_preference >/dev/null",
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
                            if [ "$1" = "post" ]; then
                              iw dev wlp1s0 set power_save off 2>/dev/null || true
                              rfkill block bluetooth 2>/dev/null || true; sleep 1; rfkill unblock bluetooth 2>/dev/null || true
                              systemctl restart bluetooth 2>/dev/null || true
                              for u in $(systemctl list-units --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do systemctl restart "${'$'}u" 2>/dev/null || true; done
                            fi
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
                        runAdminAction(
                            "iptsd Neustart",
                            "for u in \$(systemctl list-units --type=service --all --no-legend 'iptsd*' | awk '{print \$1}'); do systemctl restart \"\$u\"; done",
                            useSudo = true
                        )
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
                    padEnabled = padEnabled,
                    padSens = padSens,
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
                    }
                )

                "game" -> GameTab(
                    padEnabled = padEnabled,
                    gameSens = gameSens,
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
                    }
                )

                "files" -> FilesTab(
                    filesResult = filesResult,
                    remoteDir = remoteDir,
                    fileMsg = fileMsg,
                    sshUser = config.user,
                    clipboard = fileClipboard,
                    isBusy = fileBusy,
                    textEditorEntry = textEditorEntry,
                    textEditorContent = textEditorContent,
                    onNavigate = { nextDir ->
                        remoteDir = nextDir
                        prefs.edit().putString("remoteDir", nextDir).apply()
                        refreshFiles(nextDir)
                    },
                    onRefresh = {
                        refreshFiles(remoteDir)
                    },
                    onUploadClick = {
                        uploadPicker.launch(arrayOf("*/*"))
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
                        fileClipboard = FileClipboard(FileClipboardMode.COPY, items)
                        fileMsg = if (items.size == 1) {
                            "${items.first().name} zum Kopieren vorgemerkt — Zielordner öffnen und einfügen"
                        } else {
                            "${items.size} Einträge zum Kopieren vorgemerkt — Zielordner öffnen und einfügen"
                        }
                    },
                    onMoveItems = { items ->
                        fileClipboard = FileClipboard(FileClipboardMode.MOVE, items)
                        fileMsg = if (items.size == 1) {
                            "${items.first().name} zum Verschieben vorgemerkt — Zielordner öffnen und einfügen"
                        } else {
                            "${items.size} Einträge zum Verschieben vorgemerkt — Zielordner öffnen und einfügen"
                        }
                    },
                    onPasteHere = {
                        val cb = fileClipboard
                        if (cb != null) {
                            scope.launch {
                                fileBusy = true
                                val sources = cb.items.map { it.path }
                                val isMove = cb.mode == FileClipboardMode.MOVE
                                fileMsg = if (isMove) "Verschiebe nach $remoteDir..." else "Kopiere nach $remoteDir..."
                                val res = if (isMove) {
                                    ssh.moveRemoteEntries(config, sources, remoteDir)
                                } else {
                                    ssh.copyRemoteEntries(config, sources, remoteDir)
                                }
                                fileBusy = false
                                if (res.exitCode == 0) {
                                    if (isMove) fileClipboard = null
                                    val verb = if (isMove) "Verschoben" else "Kopiert"
                                    fileMsg = "$verb: ${cb.items.size} Eintrag/Einträge nach $remoteDir"
                                    refreshFiles(remoteDir)
                                } else {
                                    val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                    fileMsg = "Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                                }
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
                            val res = ssh.renameRemoteEntry(config, entry.path, newName)
                            fileBusy = false
                            if (res.exitCode == 0) {
                                fileMsg = "Umbenannt in $newName"
                                refreshFiles(remoteDir)
                            } else {
                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                fileMsg = "Umbenennen fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onDeleteItems = { items ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Lösche ${items.size} Eintrag/Einträge..."
                            val res = ssh.deleteRemoteEntries(config, items.map { it.path })
                            fileBusy = false
                            if (res.exitCode == 0) {
                                fileMsg = "Gelöscht: ${items.size} Eintrag/Einträge"
                                refreshFiles(remoteDir)
                            } else {
                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                fileMsg = "Löschen fehlgeschlagen: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onCreateFolder = { name ->
                        scope.launch {
                            fileBusy = true
                            val res = ssh.createRemoteDir(config, remoteDir, name)
                            fileBusy = false
                            if (res.exitCode == 0) {
                                fileMsg = "Ordner erstellt: $name"
                                refreshFiles(remoteDir)
                            } else {
                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                fileMsg = "Ordner-Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onCreateFile = { name ->
                        scope.launch {
                            fileBusy = true
                            val res = ssh.createRemoteFile(config, remoteDir, name)
                            fileBusy = false
                            if (res.exitCode == 0) {
                                fileMsg = "Datei erstellt: $name"
                                refreshFiles(remoteDir)
                            } else {
                                val err = (res.stderr.ifBlank { res.stdout }).trim().lines().lastOrNull().orEmpty()
                                fileMsg = "Datei-Fehler: ${err.ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onOpenTextEditor = { entry ->
                        scope.launch {
                            fileBusy = true
                            fileMsg = "Öffne ${entry.name}..."
                            val res = ssh.readRemoteTextFile(config, entry.path)
                            fileBusy = false
                            if (res.exitCode == 0) {
                                textEditorContent = res.stdout
                                textEditorEntry = entry
                                fileMsg = "Geöffnet: ${entry.name}"
                            } else {
                                fileMsg = "Lesefehler: ${res.stderr.trim().ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onSaveTextEditor = { entry, newContent ->
                        scope.launch {
                            fileBusy = true
                            val res = ssh.writeRemoteTextFile(config, entry.path, newContent)
                            fileBusy = false
                            if (res.exitCode == 0) {
                                textEditorEntry = null
                                fileMsg = "Gespeichert: ${entry.name}"
                                refreshFiles(remoteDir)
                            } else {
                                fileMsg = "Speicherfehler: ${res.stderr.trim().ifBlank { "Exit ${res.exitCode}" }}"
                            }
                        }
                    },
                    onCloseTextEditor = {
                        textEditorEntry = null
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
                    }
                )

                "term" -> TermTab(
                    terminalOutput = terminalOutput,
                    agentName = agentName,
                    isRunning = termRunning,
                    onSelectAgent = {
                        agentName = it
                        prefs.edit().putString("agentName", it).apply()
                    },
                    onRunShellCommand = { cmd ->
                        scope.launch {
                            termRunning = true
                            terminalOutput += "\n$ $cmd\n"
                            val res = ssh.exec(config, cmd, timeoutMs = 30000)
                            if (res.stdout.isNotBlank()) terminalOutput += res.stdout
                            if (res.stderr.isNotBlank()) terminalOutput += "\n[stderr] ${res.stderr}"
                            if (res.stdout.isBlank() && res.stderr.isBlank()) terminalOutput += "(Exit ${res.exitCode})\n"
                            termRunning = false
                        }
                    },
                    onSendAgentPrompt = { prompt ->
                        scope.launch {
                            termRunning = true
                            terminalOutput += "\n[$agentName] $prompt\n"
                            val agentCmd = when (agentName) {
                                "claude" -> "claude -p ${ssh.shQuote(prompt)}"
                                "opencode" -> "opencode run ${ssh.shQuote(prompt)}"
                                else -> "agy ${ssh.shQuote(prompt)}"
                            }
                            val full = "export PATH=\"\$HOME/.local/state/omarchy/agent-accounts/bin:\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH\"; $agentCmd"
                            val res = ssh.exec(config, full, timeoutMs = 120000)
                            if (res.stdout.isNotBlank()) terminalOutput += res.stdout + "\n"
                            if (res.stderr.isNotBlank()) terminalOutput += "[stderr] ${res.stderr}\n"
                            termRunning = false
                        }
                    },
                    onClearOutput = { terminalOutput = "" }
                )
            }
        }
    }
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
