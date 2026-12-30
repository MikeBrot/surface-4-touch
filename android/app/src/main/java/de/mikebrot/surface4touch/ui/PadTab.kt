package de.mikebrot.surface4touch.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PadTab(
    padMode: String,
    padEnabled: Boolean,
    padSens: Int,
    magicSens: Int,
    gameSens: Int,
    onPadModeChange: (String) -> Unit,
    onTogglePad: () -> Unit,
    onSensChange: (Int) -> Unit,
    onMagicSensChange: (Int) -> Unit,
    onGameSensChange: (Int) -> Unit,
    onMoveDelta: (Float, Float) -> Unit,
    onClick: (String) -> Unit,
    onScroll: (Int) -> Unit,
    onTypeText: (String, Boolean) -> Unit,
    onKey: (String) -> Unit,
    onMouseBtn: (String, Boolean) -> Unit,
    onGameKey: (String, Boolean) -> Unit,
    onGameTap: (String) -> Unit,
    onReleaseAll: () -> Unit,
    onNunchuk: (Float?, Float?, Float?, Float?, Boolean?, Boolean?, Boolean) -> Unit
) {
    var kbText by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Integrated Touchpad / Magic Mouse / Game Mode Switch
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ActionBtn(
                text = if (padMode == "pad") "● Touchpad" else "Touchpad",
                color = if (padMode == "pad") SurfaceColors.Accent else SurfaceColors.Muted,
                modifier = Modifier.weight(1f),
                onClick = { onPadModeChange("pad") }
            )
            ActionBtn(
                text = if (padMode == "magic") "● Magic Mouse" else "Magic Mouse",
                color = if (padMode == "magic") SurfaceColors.Yellow else SurfaceColors.Muted,
                modifier = Modifier.weight(1.15f),
                onClick = { onPadModeChange("magic") }
            )
            ActionBtn(
                text = if (padMode == "game") "● Game" else "Game",
                color = if (padMode == "game") SurfaceColors.Green else SurfaceColors.Muted,
                modifier = Modifier.weight(0.9f),
                onClick = { onPadModeChange("game") }
            )
        }

        if (padMode == "magic") {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                MagicMouseTab(
                    padEnabled = padEnabled,
                    magicSens = magicSens,
                    onTogglePad = onTogglePad,
                    onSensChange = onMagicSensChange,
                    onMoveDelta = onMoveDelta,
                    onClick = onClick,
                    onScroll = onScroll,
                    onKey = onKey,
                    onMouseBtn = onMouseBtn,
                    onGameKey = onGameKey,
                    onGameTap = onGameTap,
                    onReleaseAll = onReleaseAll,
                    onNunchuk = onNunchuk
                )
            }
        } else if (padMode == "game") {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                GameTab(
                    padEnabled = padEnabled,
                    gameSens = gameSens,
                    onTogglePad = onTogglePad,
                    onSensChange = onGameSensChange,
                    onMoveDelta = onMoveDelta,
                    onClick = onClick,
                    onMouseBtn = onMouseBtn,
                    onGameKey = onGameKey,
                    onGameTap = onGameTap,
                    onReleaseAll = onReleaseAll
                )
            }
        } else {
            // Top controls
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn(
                    text = if (padEnabled) "Pad: AN" else "Pad: AUS",
                    color = if (padEnabled) SurfaceColors.Green else SurfaceColors.Red,
                    onClick = onTogglePad
                )
                listOf(2, 4, 6).forEach { s ->
                    ActionBtn(
                        text = "${s}x",
                        color = if (padSens == s) SurfaceColors.Accent else SurfaceColors.Muted,
                        modifier = Modifier.weight(1f),
                        onClick = { onSensChange(s) }
                    )
                }
            }

            // Large non-scrolling Touchpad area
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (padEnabled) SurfaceColors.Card else SurfaceColors.Red.copy(alpha = 0.08f),
                border = BorderStroke(1.5.dp, if (padEnabled) SurfaceColors.Accent else SurfaceColors.Red),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(padEnabled, padSens) {
                        detectTapGestures(
                            onTap = { if (padEnabled) onClick("left") }
                        )
                    }
                    .pointerInput(padEnabled, padSens) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            if (padEnabled) {
                                onMoveDelta(dragAmount.x * padSens * 0.5f, dragAmount.y * padSens * 0.5f)
                            }
                        }
                    }
            ) {
                Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (padEnabled) "SURFACE TOUCHPAD" else "TOUCHPAD AUSGESCHALTET",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (padEnabled) SurfaceColors.Accent else SurfaceColors.Red
                        )
                        Text(
                            text = if (padEnabled) "Wischen = Maus · Tippen = Links-Klick" else "Oben auf Pad: AUS tippen zum Einschalten",
                            fontSize = 12.sp,
                            color = SurfaceColors.Muted
                        )
                    }
                }
            }

            // Mouse buttons & scroll
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("Links", SurfaceColors.Green, Modifier.weight(1f)) { onClick("left") }
                ActionBtn("2x", SurfaceColors.Accent) { onClick("double") }
                ActionBtn("Rechts", SurfaceColors.Yellow, Modifier.weight(1f)) { onClick("right") }
                ActionBtn("▲", SurfaceColors.Muted) { onScroll(3) }
                ActionBtn("▼", SurfaceColors.Muted) { onScroll(-3) }
            }

            // Text / Prompt input
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = kbText,
                    onValueChange = { kbText = it },
                    placeholder = { Text("Text/Prompt ans Surface...", fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (kbText.isNotEmpty()) {
                            val t = kbText
                            kbText = ""
                            onTypeText(t, true)
                        }
                    }),
                    modifier = Modifier.weight(1f)
                )
                ActionBtn("Tippen", SurfaceColors.Accent) {
                    if (kbText.isNotEmpty()) {
                        val t = kbText
                        kbText = ""
                        onTypeText(t, false)
                    }
                }
                ActionBtn("↵", SurfaceColors.Green) {
                    if (kbText.isNotEmpty()) {
                        val t = kbText
                        kbText = ""
                        onTypeText(t, true)
                    } else {
                        onKey("Return")
                    }
                }
            }

            // Special keys row 1
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("Esc", SurfaceColors.Muted, Modifier.weight(1f)) { onKey("Escape") }
                ActionBtn("Tab", SurfaceColors.Muted, Modifier.weight(1f)) { onKey("Tab") }
                ActionBtn("Super", SurfaceColors.Accent, Modifier.weight(1f)) { onKey("super") }
                ActionBtn("⌫", SurfaceColors.Yellow, Modifier.weight(1f)) { onKey("BackSpace") }
                ActionBtn("↵", SurfaceColors.Green, Modifier.weight(1f)) { onKey("Return") }
            }

            // Special keys row 2
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("←", SurfaceColors.Muted, Modifier.weight(1f)) { onKey("Left") }
                ActionBtn("↑", SurfaceColors.Muted, Modifier.weight(1f)) { onKey("Up") }
                ActionBtn("↓", SurfaceColors.Muted, Modifier.weight(1f)) { onKey("Down") }
                ActionBtn("→", SurfaceColors.Muted, Modifier.weight(1f)) { onKey("Right") }
                ActionBtn("^C", SurfaceColors.Red, Modifier.weight(1f)) { onKey("ctrl+c") }
                ActionBtn("^V", SurfaceColors.Accent, Modifier.weight(1f)) { onKey("ctrl+v") }
            }
        }
    }
}
