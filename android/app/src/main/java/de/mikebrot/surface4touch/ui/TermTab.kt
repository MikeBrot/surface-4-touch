package de.mikebrot.surface4touch.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TermTab(
    terminalOutput: String,
    agentName: String,
    agentTarget: String,
    vibeMode: String,
    promptDraft: String,
    isRunning: Boolean,
    onPromptDraftChange: (String) -> Unit,
    onVibeModeChange: (String) -> Unit,
    onSelectAgent: (String) -> Unit,
    onAgentTargetChange: (String) -> Unit,
    onVoiceInputClick: () -> Unit,
    onSubmitVibePrompt: (String) -> Unit,
    onRunShellCommand: (String) -> Unit,
    onOpenSurfaceTerminal: () -> Unit,
    onClearOutput: () -> Unit
) {
    val scrollState = rememberScrollState()

    LaunchedEffect(terminalOutput.length) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    val agentLabel = when (agentName) {
        "claude" -> "Claude"
        "opencode" -> "OpenCode"
        else -> "Antigravity"
    }

    val modeLabel = when (vibeMode) {
        "live" -> "Live auf Omarchy"
        "shell" -> "SSH-Shell"
        else -> "$agentLabel · ${if (agentTarget == "surface") "Surface" else "App"}"
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Vibe Term Omarchy Control Card
        SurfaceCard(borderColor = SurfaceColors.Accent) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("VIBE TERM · OMARCHY LINUX", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Accent)
                Text(modeLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Green)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn(
                    text = "KI-Agent",
                    color = if (vibeMode == "agent") SurfaceColors.Accent else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { onVibeModeChange("agent") }
                )
                ActionBtn(
                    text = "Live tippen",
                    color = if (vibeMode == "live") SurfaceColors.Green else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { onVibeModeChange("live") }
                )
                ActionBtn(
                    text = "SSH-Befehl",
                    color = if (vibeMode == "shell") SurfaceColors.Yellow else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { onVibeModeChange("shell") }
                )
            }
            if (vibeMode == "agent") {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("Antigravity", if (agentName == "agy") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { onSelectAgent("agy") }
                    ActionBtn("Claude", if (agentName == "claude") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { onSelectAgent("claude") }
                    ActionBtn("OpenCode", if (agentName == "opencode") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { onSelectAgent("opencode") }
                }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn(
                        text = if (agentTarget == "surface") "● Auf Surface öffnen" else "Auf Surface öffnen",
                        color = if (agentTarget == "surface") SurfaceColors.Green else SurfaceColors.Muted,
                        modifier = Modifier.weight(1f)
                    ) { onAgentTargetChange("surface") }
                    ActionBtn(
                        text = if (agentTarget == "app") "● Antwort in App" else "Antwort in App",
                        color = if (agentTarget == "app") SurfaceColors.Accent else SurfaceColors.Muted,
                        modifier = Modifier.weight(1f)
                    ) { onAgentTargetChange("app") }
                }
            }
            Spacer(Modifier.height(6.dp))
            val canLaunchEmptySurfaceCli = vibeMode == "agent" && agentTarget == "surface"
            val placeholder = when {
                vibeMode == "live" -> "Prompt live ins aktive Omarchy-Fenster..."
                vibeMode == "shell" -> "SSH-Befehl auf Omarchy ausführen..."
                agentTarget == "surface" -> "$agentLabel CLI auf Surface öffnen (Prompt optional)..."
                else -> "Prompt an $agentLabel (Antwort in App)..."
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = onPromptDraftChange,
                    placeholder = { Text(placeholder, fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (!isRunning && (promptDraft.isNotBlank() || canLaunchEmptySurfaceCli)) {
                            val text = promptDraft.trim()
                            onPromptDraftChange("")
                            onSubmitVibePrompt(text)
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "Vibe Term Omarchy Prompt" }
                )
                ActionBtn(
                    text = "🎤",
                    color = SurfaceColors.Yellow,
                    enabled = !isRunning,
                    modifier = Modifier.semantics { contentDescription = "Spracheingabe" },
                    onClick = onVoiceInputClick
                )
                ActionBtn(
                    text = when {
                        isRunning -> "..."
                        canLaunchEmptySurfaceCli && promptDraft.isBlank() -> "Öffnen"
                        else -> "Senden"
                    },
                    color = SurfaceColors.Green,
                    enabled = !isRunning && (promptDraft.isNotBlank() || canLaunchEmptySurfaceCli),
                    modifier = Modifier.semantics { contentDescription = "Vibe Term Senden" }
                ) {
                    val text = promptDraft.trim()
                    onPromptDraftChange("")
                    onSubmitVibePrompt(text)
                }
            }
        }

        // Live SSH Console Output
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = SurfaceColors.Background,
            border = BorderStroke(1.dp, SurfaceColors.Border),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(10.dp)
            ) {
                Text(
                    text = terminalOutput.ifBlank {
                        "Vibe Term bereit — direkt mit Omarchy Linux verbunden.\nTippen, diktieren (🎤) oder per Agent ausführen."
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = SurfaceColors.Foreground
                )
            }
        }

        // Quick Actions & Diagnostics
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ActionBtn("🖥 Term", SurfaceColors.Accent, Modifier.weight(1f), enabled = !isRunning, onClick = onOpenSurfaceTerminal)
            ActionBtn("Temp", SurfaceColors.Muted, Modifier.weight(1f), enabled = !isRunning) {
                onRunShellCommand("echo 'Profil:' \$(powerprofilesctl get); echo 'Governor:' \$(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null); echo 'Turbo aus:' \$(cat /sys/devices/system/cpu/intel_pstate/no_turbo 2>/dev/null); for z in /sys/class/thermal/thermal_zone*; do echo \"\$(cat \$z/type 2>/dev/null): \$((\$(cat \$z/temp 2>/dev/null)/1000)) C\"; done")
            }
            ActionBtn("USB", SurfaceColors.Muted, Modifier.weight(1f), enabled = !isRunning) {
                onRunShellCommand("lsusb && echo '---' && lsblk -o NAME,SIZE,TRAN,MODEL,MOUNTPOINT")
            }
            ActionBtn("Kernel", SurfaceColors.Muted, Modifier.weight(1f), enabled = !isRunning) {
                onRunShellCommand("uname -a && systemctl status 'iptsd*' --no-pager | head -n 12")
            }
            ActionBtn("Leeren", SurfaceColors.Red, onClick = onClearOutput)
        }
    }
}
