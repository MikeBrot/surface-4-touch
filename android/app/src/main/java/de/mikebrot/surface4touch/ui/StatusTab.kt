package de.mikebrot.surface4touch.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mikebrot.surface4touch.model.AppUpdateInfo
import de.mikebrot.surface4touch.model.ConnectionConfig
import de.mikebrot.surface4touch.model.DiagData
import de.mikebrot.surface4touch.model.DiscoveredHost
import de.mikebrot.surface4touch.model.MonitorStatus
import de.mikebrot.surface4touch.model.TouchSettings
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun StatusTab(
    appVersion: String,
    connectionEnabled: Boolean,
    updateInfo: AppUpdateInfo,
    collapsedSections: Set<String>,
    config: ConnectionConfig,
    status: MonitorStatus,
    diag: DiagData,
    touch: TouchSettings,
    statusMsg: String,
    discoveredHosts: List<DiscoveredHost>,
    autoConnectBusy: Boolean,
    backgroundModeEnabled: Boolean,
    agentBridgeEnabled: Boolean,
    batteryUnrestricted: Boolean,
    chargeLimit: Int,
    chargeAlertOn: Boolean,
    cpuMaxPct: Int,
    autoCoolTemp: Int,
    autoCoolOn: Boolean,
    autoGovOn: Boolean,
    onToggleSection: (String) -> Unit,
    onToggleConnection: () -> Unit,
    onAutoConnect: () -> Unit,
    onUpdateClick: () -> Unit,
    onTouchChange: (TouchSettings) -> Unit,
    onChargeLimitChange: (Int) -> Unit,
    onChargeAlertToggle: () -> Unit,
    onCpuMaxPctChange: (Int) -> Unit,
    onAutoCoolTempChange: (Int) -> Unit,
    onAutoCoolToggle: () -> Unit,
    onAutoGovToggle: () -> Unit,
    onApplyTouch: () -> Unit,
    onRunCpuProfile: (String, Boolean) -> Unit,
    onApplyCpuLimit: () -> Unit,
    onSetGovernor: (String) -> Unit,
    onInstallAutoCool: () -> Unit,
    onInstallMarvellWake: () -> Unit,
    onBluetoothReset: () -> Unit,
    onBtAudioFix: () -> Unit,
    onWifiPsOff: () -> Unit,
    onUsbEject: () -> Unit,
    onHibernate: () -> Unit,
    onRestartIptsd: () -> Unit,
    onSetBootDefault: () -> Unit,
    onRebootSurface: () -> Unit,
    onSwitchWifi: () -> Unit,
    onSelectDiscoveredHost: (DiscoveredHost) -> Unit,
    onScanUsbTether: () -> Unit,
    onSwitchAdbCable: () -> Unit,
    onToggleAutoCable: () -> Unit,
    onToggleBackgroundMode: () -> Unit,
    onToggleAgentBridge: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onAdbPair: (String, String) -> Unit,
    onAdbConnect: (String) -> Unit,
    onInstallAdbBridge: () -> Unit,
    onOpenTetherSettings: () -> Unit,
    onOpenDevSettings: () -> Unit,
    onSaveConfig: (ConnectionConfig) -> Unit,
    onImportSshKey: () -> Unit,
    onRefresh: () -> Unit
) {
    val online = status.online
    val touchOk = online && status.touchOk
    val surfaceKernel = online && status.isSurfaceKernel
    val iptsdOk = online && status.iptsdActive
    val touchFound = online && status.touchFound
    val diagOk = diag.ok
    val tempHigh = diagOk && diag.tempC >= 68
    val btBad = diagOk && !diag.bt
    val thermaldBad = diagOk && !diag.thermald
    val marvellMissing = diagOk && !diag.marvellFix
    val wakeMissing = diagOk && !diag.wakeHook
    val marvellWakeInstalled = diagOk && !marvellMissing && !wakeMissing
    val wifiPsOn = diagOk && diag.wifiPs
    val batLimitReached = diagOk && chargeAlertOn && diag.acOnline && diag.batPct >= chargeLimit
    val batLow = diagOk && !diag.acOnline && diag.batPct in 1..20

    val activeFixCount = listOf(
        touchOk,
        diagOk && diag.bootDefault,
        marvellWakeInstalled,
        diagOk && diag.btAudioFix,
        diagOk && diag.autoCoolInstalled,
        diagOk && diag.autoGovInstalled,
        diagOk && !thermaldBad,
        diagOk && !wifiPsOn
    ).count { it }

    val issues = buildList {
        if (!online) add("Surface nicht erreichbar (offline oder Port 8799 aus)" to SurfaceColors.Red)
        if (online && !surfaceKernel) add("Falscher Kernel aktiv — in linux-surface neu starten" to SurfaceColors.Red)
        if (online && !iptsdOk) add("Touch-Dienst iptsd läuft nicht" to SurfaceColors.Red)
        if (online && !touchFound) add("Kein Touchscreen-Eingabegerät erkannt" to SurfaceColors.Red)
        if (tempHigh) add("CPU warm (${diag.tempC} °C) — Kühl-Modus testen" to SurfaceColors.Yellow)
        if (btBad) add("Bluetooth-Dienst ist aus — Bluetooth Reset nutzen" to SurfaceColors.Red)
        if (thermaldBad) add("Überhitzungsschutz thermald läuft nicht" to SurfaceColors.Red)
        if (marvellMissing) add("Marvell WLAN/BT-Fix fehlt noch" to SurfaceColors.Yellow)
        if (wakeMissing) add("Standby Wake-Fix fehlt noch" to SurfaceColors.Yellow)
        if (wifiPsOn) add("WLAN-Stromsparmodus ist an" to SurfaceColors.Yellow)
        if (batLimitReached) add("Ladeziel erreicht (${diag.batPct}% / Ziel $chargeLimit%)" to SurfaceColors.Accent)
        if (batLow) add("Akku niedrig (${diag.batPct}%) — bitte laden" to SurfaceColors.Red)
    }

    var editingConn by remember { mutableStateOf(false) }
    var showAdbPanel by remember { mutableStateOf(false) }
    var adbPairAddr by remember { mutableStateOf("") }
    var adbPairCode by remember { mutableStateOf("") }
    var adbConnAddr by remember { mutableStateOf("") }
    var editHost by remember(config) { mutableStateOf(config.host) }
    var editPort by remember(config) { mutableStateOf(config.sshPort.toString()) }
    var editUser by remember(config) { mutableStateOf(config.user) }
    var editPass by remember(config) { mutableStateOf(config.password) }
    var editSudoPass by remember(config) { mutableStateOf(config.sudoPassword) }
    var editUseKey by remember(config) { mutableStateOf(config.useKeyAuth) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Header with App Version + Connection/Streaming Toggle + GitHub Update Button
        SurfaceCard(
            borderColor = when {
                !connectionEnabled -> SurfaceColors.Muted
                touchOk -> SurfaceColors.Green
                online -> SurfaceColors.Yellow
                else -> SurfaceColors.Red
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Surface Pro 4 Touch",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = SurfaceColors.Foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "v$appVersion",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SurfaceColors.Accent,
                        maxLines = 1,
                        softWrap = false
                    )
                    val powerColor = if (connectionEnabled) SurfaceColors.Green else SurfaceColors.Red
                    val powerShape = RoundedCornerShape(999.dp)
                    Surface(
                        shape = powerShape,
                        color = powerColor.copy(alpha = 0.20f),
                        border = BorderStroke(1.dp, powerColor.copy(alpha = 0.70f)),
                        modifier = Modifier
                            .clip(powerShape)
                            .clickable(onClick = onToggleConnection)
                            .semantics {
                                contentDescription = if (connectionEnabled) {
                                    "Verbindung und Streaming ausschalten"
                                } else {
                                    "Verbindung und Streaming einschalten"
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Canvas(modifier = Modifier.size(14.dp)) {
                                val sw = size.minDimension * 0.14f
                                val pad = sw
                                drawArc(
                                    color = powerColor,
                                    startAngle = -52f,
                                    sweepAngle = 284f,
                                    useCenter = false,
                                    topLeft = Offset(pad, pad),
                                    size = Size(size.width - pad * 2f, size.height - pad * 2f),
                                    style = Stroke(width = sw, cap = StrokeCap.Round)
                                )
                                drawLine(
                                    color = powerColor,
                                    start = Offset(size.width / 2f, pad * 0.6f),
                                    end = Offset(size.width / 2f, size.height * 0.50f),
                                    strokeWidth = sw,
                                    cap = StrokeCap.Round
                                )
                            }
                            Text(
                                text = if (connectionEnabled) "AN" else "AUS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = powerColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Text(
                    text = when {
                        !connectionEnabled -> "PAUSIERT"
                        touchOk -> "TOUCH OK"
                        online -> "PRÜFEN"
                        else -> "OFFLINE"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        !connectionEnabled -> SurfaceColors.Muted
                        touchOk -> SurfaceColors.Green
                        online -> SurfaceColors.Yellow
                        else -> SurfaceColors.Red
                    },
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    !connectionEnabled -> "Verbindung & Streaming ausgeschaltet (${config.user}@${config.host})"
                    online -> "Verbunden mit ${status.hostname.ifBlank { config.host }} (${config.user}@${config.host})"
                    else -> "Keine Antwort von ${config.host}:${config.monitorPort}"
                },
                fontSize = 12.sp,
                color = SurfaceColors.Muted
            )
            if (connectionEnabled && diagOk) {
                val ramTxt = if (diag.ramTotalGb > 0.0) {
                    String.format(Locale.US, "%.1f/%.1f GB frei", diag.ramAvailGb, diag.ramTotalGb)
                } else {
                    "—"
                }
                val freqShort = when {
                    diag.cpuFreqMhz >= 1000 -> String.format(Locale.US, "%.2f GHz", diag.cpuFreqMhz / 1000.0)
                    diag.cpuFreqMhz > 0 -> "${diag.cpuFreqMhz} MHz"
                    else -> ""
                }
                val coresShort = when {
                    diag.cpuCores > 0 && diag.cpuThreads > 0 && diag.cpuCores != diag.cpuThreads -> "${diag.cpuCores}K/${diag.cpuThreads}T"
                    diag.cpuCores > 0 -> "${diag.cpuCores}K"
                    else -> ""
                }
                val cpuExtra = listOf(freqShort, coresShort).filter { it.isNotEmpty() }.joinToString(" · ")
                Text(
                    text = if (cpuExtra.isNotEmpty()) {
                        "CPU ${diag.tempC} °C (${diag.cpuPct}% · $cpuExtra) · RAM $ramTxt"
                    } else {
                        "CPU ${diag.tempC} °C (${diag.cpuPct}%) · RAM $ramTxt"
                    },
                    fontSize = 12.sp,
                    color = SurfaceColors.Foreground
                )
                Text(
                    text = "Akku ${diag.batPct}% · ${diag.profile.ifBlank { "—" }}",
                    fontSize = 12.sp,
                    color = SurfaceColors.Muted
                )
            }
            Spacer(Modifier.height(6.dp))
            ActionBtn(
                text = if (autoConnectBusy) "Verbinde automatisch..." else "⚡ Automatisch verbinden",
                color = when {
                    autoConnectBusy -> SurfaceColors.Yellow
                    !connectionEnabled || !online -> SurfaceColors.Green
                    else -> SurfaceColors.Accent
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !autoConnectBusy,
                onClick = onAutoConnect
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val updLabel = when {
                    updateInfo.downloading -> "Lade APK lokal..."
                    updateInfo.checking -> "Prüfe GitHub..."
                    updateInfo.localApkPath.isNotBlank() -> "v${updateInfo.latestVersion} öffnen (Installer wählen)"
                    updateInfo.hasUpdate -> "Update v${updateInfo.latestVersion} laden"
                    else -> "Update prüfen"
                }
                val updColor = when {
                    updateInfo.localApkPath.isNotBlank() || updateInfo.hasUpdate -> SurfaceColors.Green
                    updateInfo.checking || updateInfo.downloading -> SurfaceColors.Yellow
                    else -> SurfaceColors.Accent
                }
                ActionBtn(
                    text = updLabel,
                    color = updColor,
                    modifier = Modifier.weight(1f),
                    enabled = !updateInfo.checking && !updateInfo.downloading,
                    onClick = onUpdateClick
                )
                ActionBtn("↻", SurfaceColors.Muted, onClick = onRefresh)
            }
            if (updateInfo.message.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = updateInfo.message,
                    fontSize = 11.sp,
                    color = if (updateInfo.hasUpdate) SurfaceColors.Green else SurfaceColors.Muted
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(text = statusMsg, fontSize = 12.sp, color = SurfaceColors.Accent)
        }

        // Erkannte Probleme
        SurfaceCard(
            borderColor = when {
                !connectionEnabled -> SurfaceColors.Muted
                issues.isNotEmpty() -> SurfaceColors.Yellow
                else -> SurfaceColors.Green
            },
            backgroundColor = when {
                !connectionEnabled -> SurfaceColors.CardSoft
                issues.isNotEmpty() -> SurfaceColors.Red.copy(alpha = 0.08f)
                else -> SurfaceColors.Green.copy(alpha = 0.08f)
            }
        ) {
            Text(
                text = when {
                    !connectionEnabled -> "VERBINDUNG & STREAMING AUS"
                    issues.isNotEmpty() -> "ERKANNTE PROBLEME (${issues.size})"
                    else -> "STATUS: ALLES OK"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    !connectionEnabled -> SurfaceColors.Muted
                    issues.isNotEmpty() -> SurfaceColors.Yellow
                    else -> SurfaceColors.Green
                }
            )
            Spacer(Modifier.height(6.dp))
            if (!connectionEnabled) {
                Text(
                    text = "• Verbindung und Streaming sind pausiert — oben hinter der Version wieder einschalten",
                    fontSize = 12.sp,
                    color = SurfaceColors.Muted
                )
            } else if (issues.isEmpty()) {
                Text(
                    text = if (diagOk) {
                        "• Keine offenen Probleme — CPU ${diag.tempC} °C (${diag.profile}), Touch, WLAN & BT bereit"
                    } else {
                        "• Touch, Kernel und Dienst laufen einwandfrei"
                    },
                    fontSize = 12.sp,
                    color = SurfaceColors.Green
                )
            } else {
                issues.forEach { (txt, col) ->
                    Text(text = "• $txt", fontSize = 12.sp, color = col)
                }
            }
        }

        // Installations-Uebersicht (minimierbar)
        CollapsibleCard(
            title = "INSTALLIERTE FIXES & DIENSTE",
            summary = "$activeFixCount/8 aktiv",
            summaryColor = if (activeFixCount >= 6) SurfaceColors.Green else SurfaceColors.Yellow,
            expanded = "fixes" !in collapsedSections,
            onToggle = { onToggleSection("fixes") }
        ) {
            StatusBadgeRow("Touch & Kernel", touchOk, "Boot-Standard", diagOk && diag.bootDefault)
            StatusBadgeRow("Marvell & Wake", marvellWakeInstalled, "BT-Audio Fix", diagOk && diag.btAudioFix)
            StatusBadgeRow("Auto-Kühlung", diagOk && diag.autoCoolInstalled, "Auto-Governor", diagOk && diag.autoGovInstalled)
            StatusBadgeRow("Thermald aktiv", diagOk && !thermaldBad, "WLAN PowerSave aus", diagOk && !wifiPsOn)
        }

        // Akku & Ladekontrolle (minimierbar per Tipp auf obere Leiste)
        CollapsibleCard(
            title = "AKKU & LADEKONTROLLE",
            summary = if (diagOk) "${diag.batPct}% · ${if (diag.acOnline) "Netzteil" else "Akku"}" else "—",
            summaryColor = if (batLow) SurfaceColors.Red else if (batLimitReached) SurfaceColors.Yellow else SurfaceColors.Green,
            expanded = "battery" !in collapsedSections,
            borderColor = when {
                batLow -> SurfaceColors.Red
                batLimitReached -> SurfaceColors.Yellow
                else -> SurfaceColors.Border
            },
            onToggle = { onToggleSection("battery") }
        ) {
            LinearProgressIndicator(
                progress = { (diag.batPct.coerceIn(0, 100)) / 100f },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (batLow) SurfaceColors.Red else if (batLimitReached) SurfaceColors.Yellow else SurfaceColors.Green,
                trackColor = SurfaceColors.CardSoft
            )
            Spacer(Modifier.height(8.dp))
            InfoRow("Status / Leistung", if (diagOk) "${diag.batStatus} · ${diag.powerW} W" else "—")
            InfoRow("Akku-Gesundheit / Zyklen", if (diagOk) "${diag.batHealth}% · ${diag.batCycles} Zyklen" else "—")
            Spacer(Modifier.height(6.dp))
            SliderRow("Ladelimit-Warnung", "$chargeLimit%", chargeLimit.toFloat(), 50f..100f, 9) {
                onChargeLimitChange((it / 5f).roundToInt() * 5)
            }
            ActionBtn(
                text = if (chargeAlertOn) "Lade-Warnung bei $chargeLimit%: AN" else "Lade-Warnung: AUS",
                color = if (chargeAlertOn) SurfaceColors.Green else SurfaceColors.Muted,
                modifier = Modifier.fillMaxWidth(),
                onClick = onChargeAlertToggle
            )
        }

        // Touch-Fokus & Einstellungen (minimierbar per Tipp auf obere Leiste)
        CollapsibleCard(
            title = "TOUCH-FOKUS & EINSTELLUNGEN",
            summary = "Stab. ${String.format(Locale.US, "%.2f", touch.stabHundredths / 100.0)} · Akt. ${touch.actThresh}",
            summaryColor = SurfaceColors.Muted,
            expanded = "touch" !in collapsedSections,
            onToggle = { onToggleSection("touch") }
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn("Finger (grob)", SurfaceColors.Green, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(actThresh = 18, deactThresh = 14, stabHundredths = 25, sizeMaxTenths = 28, overshootTenths = 10, disableOnPalm = true, disableOnStylus = true))
                }
                ActionBtn("Fokus (präzise)", SurfaceColors.Accent, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(actThresh = 26, deactThresh = 20, stabHundredths = 14, sizeMaxTenths = 15, overshootTenths = 3, disableOnPalm = true, disableOnStylus = true))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn("Standard", SurfaceColors.Muted, Modifier.weight(1f)) {
                    onTouchChange(TouchSettings())
                }
                ActionBtn("Sensibel", SurfaceColors.Yellow, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(actThresh = 16, deactThresh = 12, stabHundredths = 3, sizeMaxTenths = 22, overshootTenths = 6, disableOnPalm = true, disableOnStylus = true))
                }
            }
            Spacer(Modifier.height(8.dp))
            SliderRow("Fokus-Stabilisierung", String.format(Locale.US, "%.2f cm", touch.stabHundredths / 100.0), touch.stabHundredths.toFloat(), 2f..30f) {
                onTouchChange(touch.copy(stabHundredths = it.roundToInt()))
            }
            SliderRow("Fingerspitzen-Filter", String.format(Locale.US, "%.1f cm", touch.sizeMaxTenths / 10.0), touch.sizeMaxTenths.toFloat(), 10f..30f) {
                onTouchChange(touch.copy(sizeMaxTenths = it.roundToInt()))
            }
            SliderRow("Empfindlichkeit", "${touch.actThresh}", touch.actThresh.toFloat(), 8f..45f) {
                val a = it.roundToInt()
                onTouchChange(touch.copy(actThresh = a, deactThresh = minOf(touch.deactThresh, a)))
            }
            SliderRow("Loslass-Schwelle", "${touch.deactThresh}", touch.deactThresh.toFloat(), 6f..40f) {
                val d = it.roundToInt()
                onTouchChange(touch.copy(deactThresh = d, actThresh = maxOf(touch.actThresh, d)))
            }
            SliderRow("Rand-Toleranz", String.format(Locale.US, "%.1f cm", touch.overshootTenths / 10.0), touch.overshootTenths.toFloat(), 0f..20f) {
                onTouchChange(touch.copy(overshootTenths = it.roundToInt()))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (touch.disableOnPalm) "Handballen: AN" else "Handballen: AUS", if (touch.disableOnPalm) SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(disableOnPalm = !touch.disableOnPalm))
                }
                ActionBtn(if (touch.disableOnStylus) "Stift-Sperre: AN" else "Stift-Sperre: AUS", if (touch.disableOnStylus) SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(disableOnStylus = !touch.disableOnStylus))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (touch.touchEnabled) "Touch: AN" else "Touch: AUS", if (touch.touchEnabled) SurfaceColors.Green else SurfaceColors.Red, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(touchEnabled = !touch.touchEnabled))
                }
                ActionBtn(if (touch.stylusEnabled) "Stift: AN" else "Stift: AUS", if (touch.stylusEnabled) SurfaceColors.Green else SurfaceColors.Red, Modifier.weight(1f)) {
                    onTouchChange(touch.copy(stylusEnabled = !touch.stylusEnabled))
                }
            }
            Spacer(Modifier.height(8.dp))
            ActionBtn("Auf Surface anwenden", SurfaceColors.Green, Modifier.fillMaxWidth(), onClick = onApplyTouch)
        }

        // Prozessor & Ueberhitzungsschutz (minimierbar per Tipp auf obere Leiste)
        val cpuFreqText = when {
            !diagOk || diag.cpuFreqMhz <= 0 -> "—"
            diag.cpuFreqMhz >= 1000 -> String.format(Locale.US, "%.2f GHz", diag.cpuFreqMhz / 1000.0)
            else -> "${diag.cpuFreqMhz} MHz"
        }
        val cpuCoresText = when {
            !diagOk || (diag.cpuCores <= 0 && diag.cpuThreads <= 0) -> "—"
            diag.cpuCores > 0 && diag.cpuThreads > 0 && diag.cpuCores != diag.cpuThreads -> "${diag.cpuCores} Kerne / ${diag.cpuThreads} Threads"
            else -> "${if (diag.cpuCores > 0) diag.cpuCores else diag.cpuThreads} Kerne"
        }
        val cpuCoreFreqsText = if (diagOk && diag.cpuCoreFreqsMhz.isNotEmpty()) {
            diag.cpuCoreFreqsMhz.joinToString(" · ") { mhz ->
                String.format(Locale.US, "%.1f", mhz / 1000.0)
            } + " GHz"
        } else {
            ""
        }
        CollapsibleCard(
            title = "PROZESSOR & THERMIK",
            summary = if (diagOk) {
                listOf(
                    "${diag.tempC} °C",
                    "${diag.cpuPct}%",
                    if (diag.cpuFreqMhz > 0) cpuFreqText else ""
                ).filter { it.isNotEmpty() }.joinToString(" · ")
            } else {
                "—"
            },
            summaryColor = if (tempHigh) SurfaceColors.Yellow else SurfaceColors.Green,
            expanded = "cpu" !in collapsedSections,
            onToggle = { onToggleSection("cpu") }
        ) {
            InfoRow("CPU-Auslastung / Temp", if (diagOk) "${diag.cpuPct}% · ${diag.tempC} °C" else "—")
            InfoRow("Aktuelle Taktfrequenz", cpuFreqText)
            InfoRow("CPU-Kerne", cpuCoresText)
            if (cpuCoreFreqsText.isNotEmpty()) {
                InfoRow("Kerntakte", cpuCoreFreqsText)
            }
            InfoRow(
                "Verfügbarer RAM",
                if (diagOk && diag.ramTotalGb > 0.0) {
                    String.format(Locale.US, "%.1f GB frei von %.1f GB", diag.ramAvailGb, diag.ramTotalGb)
                } else {
                    "—"
                }
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val coolActive = diag.profile == "power-saver" && !diag.turboOn
                ActionBtn(if (coolActive) "✓ Kühl (Turbo aus)" else "Kühl (Turbo aus)", if (coolActive) SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onRunCpuProfile("power-saver", false)
                }
                ActionBtn(if (diag.profile == "balanced") "✓ Ausgewogen" else "Ausgewogen", if (diag.profile == "balanced") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onRunCpuProfile("balanced", true)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (diag.profile == "performance") "✓ Leistung" else "Leistung", if (diag.profile == "performance") SurfaceColors.Red else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onRunCpuProfile("performance", true)
                }
                ActionBtn(if (diag.gov == "powersave") "✓ Gov: Powersave" else "Gov: Powersave", if (diag.gov == "powersave") SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onSetGovernor("powersave")
                }
            }
            Spacer(Modifier.height(6.dp))
            ActionBtn(
                if (diag.gov == "performance") "✓ Gov: Performance" else "Gov: Performance",
                if (diag.gov == "performance") SurfaceColors.Yellow else SurfaceColors.Muted,
                Modifier.fillMaxWidth()
            ) { onSetGovernor("performance") }
            Spacer(Modifier.height(8.dp))
            SliderRow("Max. CPU-Leistung (Intel P-State)", "$cpuMaxPct%", cpuMaxPct.toFloat(), 30f..100f) {
                onCpuMaxPctChange((it / 5f).roundToInt() * 5)
            }
            ActionBtn("CPU-Limit ($cpuMaxPct%) anwenden", SurfaceColors.Accent, Modifier.fillMaxWidth(), onClick = onApplyCpuLimit)
            Spacer(Modifier.height(8.dp))
            SliderRow("Auto-Kühlung ab Temperatur", "$autoCoolTemp °C", autoCoolTemp.toFloat(), 55f..90f) {
                onAutoCoolTempChange(it.roundToInt())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (autoCoolOn) "Auto-Kühl: AN" else "Auto-Kühl: AUS", if (autoCoolOn) SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f), onClick = onAutoCoolToggle)
                ActionBtn(if (autoGovOn) "Auto-Gov: AN" else "Auto-Gov: AUS", if (autoGovOn) SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f), onClick = onAutoGovToggle)
            }
            Spacer(Modifier.height(6.dp))
            val autoInst = diagOk && (diag.autoCoolInstalled || diag.autoGovInstalled)
            ActionBtn(
                if (autoInst) "✓ Auto-Regelung aktiv (aktualisieren)" else "○ Auto-Regelung installieren",
                if (autoInst) SurfaceColors.Green else SurfaceColors.Yellow,
                Modifier.fillMaxWidth(),
                onClick = onInstallAutoCool
            )
        }

        // Verbindungen (minimierbar)
        CollapsibleCard(
            title = "VERBINDUNGEN: WLAN, BT & USB",
            summary = if (diagOk) diag.ssid.ifBlank { config.host } else "—",
            summaryColor = SurfaceColors.Muted,
            expanded = "conn_hw" !in collapsedSections,
            onToggle = { onToggleSection("conn_hw") }
        ) {
            InfoRow("WLAN", if (diagOk) diag.ssid.ifBlank { config.host } else "—")
            InfoRow("Bluetooth", if (diagOk) if (diag.btDevs.isNotEmpty()) diag.btDevs.joinToString(", ") else "Keines" else "—")
            InfoRow("USB-Laufwerke", if (diagOk) if (diag.usbDisks.isNotEmpty()) "${diag.usbDisks.size} angeschlossen" else "Keine" else "—")
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (marvellWakeInstalled) "✓ Marvell & Wake" else "○ Marvell & Wake", if (marvellWakeInstalled) SurfaceColors.Green else SurfaceColors.Yellow, Modifier.weight(1f), onClick = onInstallMarvellWake)
                ActionBtn("Bluetooth Reset", SurfaceColors.Accent, Modifier.weight(1f), onClick = onBluetoothReset)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (diagOk && diag.btAudioFix) "✓ BT-Audio Fix" else "○ BT-Audio Fix", if (diagOk && diag.btAudioFix) SurfaceColors.Green else SurfaceColors.Yellow, Modifier.weight(1f), onClick = onBtAudioFix)
                ActionBtn(if (diagOk && !wifiPsOn) "✓ WLAN PowerSave" else "○ WLAN PowerSave", if (diagOk && !wifiPsOn) SurfaceColors.Green else SurfaceColors.Yellow, Modifier.weight(1f), onClick = onWifiPsOff)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn("USB auswerfen", SurfaceColors.Yellow, Modifier.weight(1f), onClick = onUsbEject)
                ActionBtn("Ruhezustand", SurfaceColors.Muted, Modifier.weight(1f), onClick = onHibernate)
            }
        }

        // Fernsteuerung (minimierbar)
        CollapsibleCard(
            title = "SURFACE FERNSTEUERUNG",
            summary = if (diagOk && diag.bootDefault) "Boot: Surface" else "",
            summaryColor = SurfaceColors.Green,
            expanded = "remote" !in collapsedSections,
            onToggle = { onToggleSection("remote") }
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(if (diagOk && diag.bootDefault) "✓ Boot: Surface" else "○ Boot: Surface", if (diagOk && diag.bootDefault) SurfaceColors.Green else SurfaceColors.Yellow, Modifier.weight(1f), onClick = onSetBootDefault)
                ActionBtn("iptsd Neustart", SurfaceColors.Yellow, Modifier.weight(1f), onClick = onRestartIptsd)
                ActionBtn("Neustart", SurfaceColors.Red, onClick = onRebootSurface)
            }
        }

        // Verbindung & SSH Login (minimierbar)
        CollapsibleCard(
            title = "VERBINDUNG: ${config.connMode}",
            summary = "${config.user}@${config.host}",
            summaryColor = if (online) SurfaceColors.Green else SurfaceColors.Muted,
            expanded = "login" !in collapsedSections,
            onToggle = { onToggleSection("login") }
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${config.user}@${config.host}:${config.sshPort}",
                    fontSize = 11.sp,
                    color = SurfaceColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (diagOk && diag.adbBridge) "✓ ADB-Bridge" else "○ ADB-Bridge",
                    fontSize = 11.sp,
                    color = if (diagOk && diag.adbBridge) SurfaceColors.Green else SurfaceColors.Muted
                )
            }
            Spacer(Modifier.height(8.dp))
            ActionBtn(
                text = if (autoConnectBusy) "Verbinde automatisch..." else "⚡ Automatisch verbinden (Kabel & WLAN)",
                color = if (autoConnectBusy) SurfaceColors.Yellow else SurfaceColors.Green,
                modifier = Modifier.fillMaxWidth(),
                enabled = !autoConnectBusy,
                onClick = onAutoConnect
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn(
                    text = if (config.connMode == "WLAN") "● WLAN Suchen" else "WLAN Suchen",
                    color = if (config.connMode == "WLAN") SurfaceColors.Green else SurfaceColors.Accent,
                    modifier = Modifier.weight(1f),
                    onClick = onSwitchWifi
                )
                ActionBtn(
                    text = if (config.connMode == "USB") "● USB-Tether" else "USB-Tether",
                    color = if (config.connMode == "USB") SurfaceColors.Green else SurfaceColors.Accent,
                    modifier = Modifier.weight(1f),
                    onClick = onScanUsbTether
                )
                ActionBtn(
                    text = if (config.connMode == "ADB") "● ADB-Kabel" else "ADB-Kabel",
                    color = if (config.connMode == "ADB") SurfaceColors.Green else SurfaceColors.Yellow,
                    modifier = Modifier.weight(1f),
                    onClick = onSwitchAdbCable
                )
            }
            if (discoveredHosts.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("GEFUNDENE GERÄTE IM WLAN (TIPPEN ZUM VERBINDEN)", fontSize = 11.sp, color = SurfaceColors.Muted)
                Spacer(Modifier.height(4.dp))
                discoveredHosts.forEach { dh ->
                    val prefix = when (dh.kind) {
                        "surface" -> "● Surface"
                        "omarchy" -> "● Omarchy"
                        else -> "○ Linux SSH"
                    }
                    ActionBtn(
                        text = "$prefix: ${dh.name} (${dh.ip})",
                        color = if (config.host == dh.ip) SurfaceColors.Green else if (dh.kind == "surface" || dh.kind == "omarchy") SurfaceColors.Accent else SurfaceColors.Muted,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        onClick = { onSelectDiscoveredHost(dh) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(
                    text = if (backgroundModeEnabled) "Hintergrund: AN" else "Hintergrund: AUS",
                    color = if (backgroundModeEnabled) SurfaceColors.Green else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleBackgroundMode
                )
                ActionBtn(
                    text = if (agentBridgeEnabled && backgroundModeEnabled) "KI-Bridge: AN" else "KI-Bridge: AUS",
                    color = if (agentBridgeEnabled && backgroundModeEnabled) SurfaceColors.Green else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleAgentBridge
                )
            }
            Spacer(Modifier.height(6.dp))
            ActionBtn(
                text = if (batteryUnrestricted) "✓ Android Akku-Freigabe: Uneingeschränkt" else "Akku-Freigabe für Hintergrund öffnen",
                color = if (batteryUnrestricted) SurfaceColors.Green else SurfaceColors.Yellow,
                modifier = Modifier.fillMaxWidth(),
                onClick = onRequestBatteryUnrestricted
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn(
                    text = if (config.autoCableConnect) "Auto bei Kabel: AN" else "Auto bei Kabel: AUS",
                    color = if (config.autoCableConnect) SurfaceColors.Green else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleAutoCable
                )
                ActionBtn(
                    text = if (showAdbPanel) "ADB Pair / Kabel ▲" else "ADB Pair / Kabel ▼",
                    color = if (showAdbPanel) SurfaceColors.Yellow else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { showAdbPanel = !showAdbPanel }
                )
            }
            if (showAdbPanel) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("USB-Tethering Menü", SurfaceColors.Accent, Modifier.weight(1f), onClick = onOpenTetherSettings)
                    ActionBtn("Entwickleroptionen", SurfaceColors.Accent, Modifier.weight(1f), onClick = onOpenDevSettings)
                }
                Spacer(Modifier.height(6.dp))
                ActionBtn(
                    text = if (diagOk && diag.adbBridge) "✓ ADB-Kabel-Bridge aktiv (neu einrichten)" else "○ ADB-Kabel-Bridge auf Surface einrichten",
                    color = if (diagOk && diag.adbBridge) SurfaceColors.Green else SurfaceColors.Yellow,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onInstallAdbBridge
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = adbPairAddr,
                    onValueChange = { adbPairAddr = it },
                    label = { Text("ADB Pair IP:Port (z. B. 192.168.178.42:37123)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = adbPairCode,
                        onValueChange = { adbPairCode = it },
                        label = { Text("6-stelliger Code") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    ActionBtn("ADB Pair", SurfaceColors.Yellow) {
                        onAdbPair(adbPairAddr, adbPairCode)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = adbConnAddr,
                        onValueChange = { adbConnAddr = it },
                        label = { Text("ADB Connect IP:Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    ActionBtn("Connect", SurfaceColors.Green) {
                        onAdbConnect(adbConnAddr)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (editingConn) {
                OutlinedTextField(value = editHost, onValueChange = { editHost = it }, label = { Text("Surface IP") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = editUser, onValueChange = { editUser = it }, label = { Text("Benutzer") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = editPort, onValueChange = { editPort = it }, label = { Text("SSH-Port") }, singleLine = true, modifier = Modifier.weight(0.5f))
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn(if (!editUseKey) "● Passwort" else "Passwort", if (!editUseKey) SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { editUseKey = false }
                    ActionBtn(if (editUseKey) "● SSH-Schlüssel" else "SSH-Schlüssel", if (editUseKey) SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { editUseKey = true }
                }
                Spacer(Modifier.height(6.dp))
                if (!editUseKey) {
                    OutlinedTextField(
                        value = editPass,
                        onValueChange = { editPass = it },
                        label = { Text("SSH-Passwort (auch für sudo)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    ActionBtn(
                        text = if (config.privateKeyPem.isNotBlank()) "✓ SSH-Schlüssel geladen (neu wählen)" else "SSH-Schlüsseldatei importieren",
                        color = if (config.privateKeyPem.isNotBlank()) SurfaceColors.Green else SurfaceColors.Yellow,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onImportSshKey
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = editSudoPass,
                        onValueChange = { editSudoPass = it },
                        label = { Text("Sudo-Passwort (optional für Admin-Fixes)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("Speichern", SurfaceColors.Green, Modifier.weight(1f)) {
                        val h = editHost.trim().ifBlank { config.host }
                        onSaveConfig(
                            config.copy(
                                host = h,
                                wifiHost = if (config.connMode == "WLAN") h else config.wifiHost,
                                sshPort = editPort.trim().toIntOrNull() ?: 22,
                                user = editUser.trim().ifBlank { config.user },
                                password = editPass,
                                sudoPassword = editSudoPass,
                                useKeyAuth = editUseKey
                            )
                        )
                        editingConn = false
                    }
                    ActionBtn("Abbrechen", SurfaceColors.Muted, Modifier.weight(1f)) { editingConn = false }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("SSH / Login ändern", SurfaceColors.Accent, Modifier.weight(1f)) { editingConn = true }
                    ActionBtn("Aktualisieren", SurfaceColors.Green, onClick = onRefresh)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CollapsibleCard(
    title: String,
    summary: String = "",
    summaryColor: Color = SurfaceColors.Muted,
    expanded: Boolean,
    borderColor: Color = SurfaceColors.Border,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    SurfaceCard(borderColor = borderColor) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = (if (expanded) "▾ " else "▸ ") + title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SurfaceColors.Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun StatusBadgeRow(label1: String, ok1: Boolean, label2: String, ok2: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = (if (ok1) "✓ " else "○ ") + label1,
            fontSize = 12.sp,
            color = if (ok1) SurfaceColors.Green else SurfaceColors.Yellow,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = (if (ok2) "✓ " else "○ ") + label2,
            fontSize = 12.sp,
            color = if (ok2) SurfaceColors.Green else SurfaceColors.Yellow,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, fontSize = 12.sp, color = SurfaceColors.Muted)
        Text(text = value, fontSize = 12.sp, color = SurfaceColors.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = label, fontSize = 12.sp, color = SurfaceColors.Foreground)
            Text(text = valueText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SurfaceColors.Accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = SurfaceColors.Accent,
                activeTrackColor = SurfaceColors.Accent,
                inactiveTrackColor = SurfaceColors.CardSoft
            )
        )
    }
}
