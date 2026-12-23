package de.mikebrot.surface4touch.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun GameTab(
    padEnabled: Boolean,
    gameSens: Int,
    onTogglePad: () -> Unit,
    onSensChange: (Int) -> Unit,
    onMoveDelta: (Float, Float) -> Unit,
    onClick: (String) -> Unit,
    onMouseBtn: (String, Boolean) -> Unit,
    onGameKey: (String, Boolean) -> Unit,
    onGameTap: (String) -> Unit,
    onReleaseAll: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ActionBtn(
                text = if (padEnabled) "Pad: AN" else "Pad: AUS",
                color = if (padEnabled) SurfaceColors.Green else SurfaceColors.Red,
                onClick = onTogglePad
            )
            listOf(2, 4, 6).forEach { s ->
                ActionBtn(
                    text = "${s}x",
                    color = if (gameSens == s) SurfaceColors.Accent else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { onSensChange(s) }
                )
            }
            ActionBtn("Esc", SurfaceColors.Red) { onGameTap("esc") }
        }

        // Large Aim / Camera Look Pad
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (padEnabled) SurfaceColors.Card else SurfaceColors.Red.copy(alpha = 0.08f),
            border = BorderStroke(1.5.dp, if (padEnabled) SurfaceColors.Green else SurfaceColors.Red),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(padEnabled, gameSens) {
                    detectTapGestures(onTap = { if (padEnabled) onClick("left") })
                }
                .pointerInput(padEnabled, gameSens) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        if (padEnabled) {
                            onMoveDelta(dragAmount.x * gameSens * 0.55f, dragAmount.y * gameSens * 0.55f)
                        }
                    }
                }
        ) {
            Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (padEnabled) "GAMING AIM / LOOK PAD" else "PAD AUSGESCHALTET",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (padEnabled) SurfaceColors.Green else SurfaceColors.Red
                    )
                    Text(
                        text = if (padEnabled) "Wischen = Kamera/Maus · Tippen = Feuer" else "Oben auf Pad: AUS tippen zum Aktivieren",
                        fontSize = 12.sp,
                        color = SurfaceColors.Muted
                    )
                }
            }
        }

        // Split Controls: Left WASD, Right Fire/Aim/Actions
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HoldPad("Q", SurfaceColors.Muted, Modifier.weight(1f), 54.dp, { onGameKey("q", true) }, { onGameKey("q", false) })
                    HoldPad("W", SurfaceColors.Accent, Modifier.weight(1f), 54.dp, { onGameKey("w", true) }, { onGameKey("w", false) })
                    HoldPad("E", SurfaceColors.Accent, Modifier.weight(1f), 54.dp, { onGameKey("e", true) }, { onGameKey("e", false) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HoldPad("A", SurfaceColors.Accent, Modifier.weight(1f), 54.dp, { onGameKey("a", true) }, { onGameKey("a", false) })
                    HoldPad("S", SurfaceColors.Accent, Modifier.weight(1f), 54.dp, { onGameKey("s", true) }, { onGameKey("s", false) })
                    HoldPad("D", SurfaceColors.Accent, Modifier.weight(1f), 54.dp, { onGameKey("d", true) }, { onGameKey("d", false) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HoldPad("SPRINT", SurfaceColors.Yellow, Modifier.weight(1f), 46.dp, { onGameKey("shift", true) }, { onGameKey("shift", false) })
                    HoldPad("DUCKEN", SurfaceColors.Muted, Modifier.weight(1f), 46.dp, { onGameKey("ctrl", true) }, { onGameKey("ctrl", false) })
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HoldPad("FEUER", SurfaceColors.Red, Modifier.weight(1f), 54.dp, { onMouseBtn("left", true) }, { onMouseBtn("left", false) })
                    HoldPad("ZIELEN", SurfaceColors.Yellow, Modifier.weight(1f), 54.dp, { onMouseBtn("right", true) }, { onMouseBtn("right", false) })
                }
                HoldPad("SPRUNG (SPACE)", SurfaceColors.Green, Modifier.fillMaxWidth(), 54.dp, { onGameKey("space", true) }, { onGameKey("space", false) })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("R", SurfaceColors.Foreground, Modifier.weight(1f).height(46.dp)) { onGameTap("r") }
                    ActionBtn("F", SurfaceColors.Foreground, Modifier.weight(1f).height(46.dp)) { onGameTap("f") }
                    ActionBtn("STOP", SurfaceColors.Red, Modifier.weight(1f).height(46.dp), onClick = onReleaseAll)
                }
            }
        }
    }
}

@Composable
private fun HoldPad(
    label: String,
    color: Color,
    modifier: Modifier,
    height: Dp,
    onDown: () -> Unit,
    onUp: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = if (pressed) 0.45f else 0.18f),
        border = BorderStroke(1.dp, color.copy(alpha = if (pressed) 1f else 0.6f)),
        modifier = modifier
            .height(height)
            .pointerInput(label) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onDown()
                    waitForUpOrCancellation()
                    pressed = false
                    onUp()
                }
            }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = if (label.length <= 2) 16.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (pressed) SurfaceColors.Foreground else color
            )
        }
    }
}
