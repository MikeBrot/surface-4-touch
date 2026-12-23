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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TermTab(
    terminalOutput: String,
    agentName: String,
    isRunning: Boolean,
    onSelectAgent: (String) -> Unit,
    onRunShellCommand: (String) -> Unit,
    onSendAgentPrompt: (String) -> Unit,
    onClearOutput: () -> Unit
) {
    var cmdInput by remember { mutableStateOf("") }
    var agentPrompt by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()

    LaunchedEffect(terminalOutput.length) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // KI-Agent Prompt Card
        SurfaceCard(borderColor = SurfaceColors.Accent) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("SURFACE KI-AGENT PROMPT", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Accent)
                Text(agentName, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Green)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionBtn("Antigravity", if (agentName == "agy") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { onSelectAgent("agy") }
                ActionBtn("Claude", if (agentName == "claude") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { onSelectAgent("claude") }
                ActionBtn("OpenCode", if (agentName == "opencode") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { onSelectAgent("opencode") }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = agentPrompt,
                    onValueChange = { agentPrompt = it },
                    placeholder = { Text("Prompt an $agentName auf dem Surface...", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                ActionBtn("Senden", SurfaceColors.Green, enabled = !isRunning && agentPrompt.isNotBlank()) {
                    val p = agentPrompt.trim()
                    agentPrompt = ""
                    onSendAgentPrompt(p)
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
                    text = terminalOutput.ifBlank { "SSH-Konsole bereit. Befehl unten eingeben oder Schnell-Button nutzen." },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = SurfaceColors.Foreground
                )
            }
        }

        // Quick diagnostics commands
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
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

        // Command input bar
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = cmdInput,
                onValueChange = { cmdInput = it },
                placeholder = { Text("SSH-Befehl ausführen...", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (cmdInput.isNotBlank() && !isRunning) {
                        val c = cmdInput.trim()
                        cmdInput = ""
                        onRunShellCommand(c)
                    }
                }),
                modifier = Modifier.weight(1f)
            )
            ActionBtn(if (isRunning) "..." else "Run", SurfaceColors.Accent, enabled = !isRunning && cmdInput.isNotBlank()) {
                val c = cmdInput.trim()
                cmdInput = ""
                onRunShellCommand(c)
            }
        }
    }
}
