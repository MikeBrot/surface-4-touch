package de.mikebrot.surface4touch.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

@Composable
fun MagicMouseTab(
    padEnabled: Boolean,
    magicSens: Int,
    onTogglePad: () -> Unit,
    onSensChange: (Int) -> Unit,
    onMoveDelta: (Float, Float) -> Unit,
    onClick: (String) -> Unit,
    onScroll: (Int) -> Unit,
    onKey: (String) -> Unit,
    onMouseBtn: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val hasGyro = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED) != null
    }

    var airToggleOn by remember { mutableStateOf(false) }
    var airHoldActive by remember { mutableStateOf(false) }
    val airRunning = padEnabled && hasGyro && (airToggleOn || airHoldActive)

    val latestMoveDelta by rememberUpdatedState(onMoveDelta)
    val latestSens by rememberUpdatedState(magicSens)

    // Gyroscope + Gravity-projected Air-Mouse engine (works at any hand tilt without roll drift)
    DisposableEffect(airRunning, sensorManager) {
        if (!airRunning || sensorManager == null) {
            onDispose { }
        } else {
            val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                ?: sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            val gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

            var gx = 0f
            var gy = 0.707f
            var gz = 0.707f
            var lastTs = 0L

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                            val x = event.values[0]
                            val y = event.values[1]
                            val z = event.values[2]
                            val len = sqrt(x * x + y * y + z * z)
                            if (len > 1f) {
                                // Low-pass smooth normalized gravity vector
                                val nx = x / len
                                val ny = y / len
                                val nz = z / len
                                gx = gx * 0.8f + nx * 0.2f
                                gy = gy * 0.8f + ny * 0.2f
                                gz = gz * 0.8f + nz * 0.2f
                            }
                        }

                        Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> {
                            if (lastTs == 0L) {
                                lastTs = event.timestamp
                                return
                            }
                            val dt = ((event.timestamp - lastTs) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                            lastTs = event.timestamp

                            val wx = event.values[0]
                            val wy = event.values[1]
                            val wz = event.values[2]

                            // Project angular velocity onto world-up (gravity) for drift-free horizontal yaw
                            val yaw = wx * gx + wy * gy + wz * gz
                            val pitch = wx

                            val deadzone = 0.032f
                            val cy = if (abs(yaw) < deadzone) 0f else yaw
                            val cp = if (abs(pitch) < deadzone) 0f else pitch
                            if (cy == 0f && cp == 0f) return

                            val mag = hypot(cy, cp)
                            val accel = 1f + (mag * 0.35f).coerceAtMost(1.8f)
                            val scale = latestSens * 230f * dt * accel
                            latestMoveDelta(-cy * scale, -cp * scale)
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }

            if (gyro != null) {
                sensorManager.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME)
            }
            if (gravitySensor != null) {
                sensorManager.registerListener(listener, gravitySensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose {
                sensorManager.unregisterListener(listener)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Top control bar: Air-Mouse toggle + Sensitivity
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ActionBtn(
                text = when {
                    !padEnabled -> "Maus: AUS"
                    !hasGyro -> "Kein Gyro"
                    airToggleOn -> "● Air-Maus: AN"
                    else -> "Air-Maus: AUS"
                },
                color = when {
                    !padEnabled -> SurfaceColors.Red
                    !hasGyro -> SurfaceColors.Muted
                    airToggleOn -> SurfaceColors.Green
                    else -> SurfaceColors.Accent
                },
                onClick = {
                    if (!padEnabled) {
                        onTogglePad()
                    } else if (hasGyro) {
                        airToggleOn = !airToggleOn
                    }
                }
            )
            listOf(2, 4, 6, 8).forEach { s ->
                ActionBtn(
                    text = "${s}x",
                    color = if (magicSens == s) SurfaceColors.Accent else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { onSensChange(s) }
                )
            }
        }

        // Apple Magic Mouse Multi-Touch Surface (1-finger move, top-left/right click zones, 2-finger scroll & swipe)
        Surface(
            shape = RoundedCornerShape(36.dp),
            color = when {
                !padEnabled -> SurfaceColors.Red.copy(alpha = 0.08f)
                airRunning -> SurfaceColors.Green.copy(alpha = 0.10f)
                else -> SurfaceColors.Card
            },
            border = BorderStroke(
                width = 1.8.dp,
                color = when {
                    !padEnabled -> SurfaceColors.Red
                    airRunning -> SurfaceColors.Green
                    else -> SurfaceColors.Accent
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(padEnabled, magicSens) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        if (!padEnabled) {
                            waitForUpOrCancellation()
                            return@awaitEachGesture
                        }

                        val startPos = firstDown.position
                        var maxPointers = 1
                        var totalDrag = 0f
                        var scrollAcc = 0f
                        var swipeXAcc = 0f
                        var swipeTriggered = false
                        var prevCentroid: Offset? = null
                        var prevSinglePos = startPos

                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) break

                            if (active.size > maxPointers) {
                                maxPointers = active.size
                                prevCentroid = null
                            }

                            if (active.size == 1 && maxPointers == 1) {
                                val c = active.first()
                                val delta = c.position - prevSinglePos
                                prevSinglePos = c.position
                                totalDrag += hypot(delta.x, delta.y)
                                if (totalDrag > 6f) {
                                    c.consume()
                                    onMoveDelta(delta.x * magicSens * 0.55f, delta.y * magicSens * 0.55f)
                                }
                            } else if (active.size >= 2) {
                                var sumX = 0f
                                var sumY = 0f
                                active.forEach {
                                    sumX += it.position.x
                                    sumY += it.position.y
                                }
                                val centroid = Offset(sumX / active.size, sumY / active.size)
                                val last = prevCentroid
                                prevCentroid = centroid
                                if (last != null) {
                                    val dx = centroid.x - last.x
                                    val dy = centroid.y - last.y
                                    totalDrag += hypot(dx, dy)
                                    active.forEach { it.consume() }

                                    if (abs(dy) >= abs(dx) * 0.8f) {
                                        scrollAcc += dy
                                        val step = 26f
                                        while (abs(scrollAcc) >= step) {
                                            val dir = if (scrollAcc > 0f) 1 else -1
                                            onScroll(dir)
                                            scrollAcc -= dir * step
                                        }
                                    } else if (!swipeTriggered) {
                                        swipeXAcc += dx
                                        if (abs(swipeXAcc) > 130f) {
                                            swipeTriggered = true
                                            onKey(if (swipeXAcc > 0f) "alt+Left" else "alt+Right")
                                        }
                                    }
                                }
                            }
                        }

                        // Gesture ended: handle taps if minimal movement
                        if (totalDrag < 18f && !swipeTriggered) {
                            when {
                                maxPointers >= 2 -> onClick("right")
                                startPos.x > size.width * 0.52f && startPos.y < size.height * 0.48f -> onClick("right")
                                else -> onClick("left")
                            }
                        }
                    }
                }
        ) {
            Box(Modifier.fillMaxSize().padding(14.dp)) {
                // Subtle Magic Mouse top Left / Right click zone guide
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LINKS-ZONE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SurfaceColors.Muted.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight(0.75f)
                            .background(SurfaceColors.Border)
                    )
                    Text(
                        text = "RECHTS-ZONE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SurfaceColors.Muted.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Center status & gesture guide
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = when {
                            !padEnabled -> "MAGIC MOUSE AUS"
                            airRunning -> "AIR-MAUS AKTIV"
                            else -> "MAGIC MOUSE"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            !padEnabled -> SurfaceColors.Red
                            airRunning -> SurfaceColors.Green
                            else -> SurfaceColors.Accent
                        }
                    )
                    Text(
                        text = if (airRunning) {
                            "Handy in der Luft bewegen wie eine Fernbedienung"
                        } else {
                            "1 Finger = Maus · 2 Finger = Scroll & Zurück/Vor"
                        },
                        fontSize = 12.sp,
                        color = SurfaceColors.Muted,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Oben rechts oder 2 Finger tippen = Rechtsklick",
                        fontSize = 11.sp,
                        color = SurfaceColors.Muted.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Thumb mouse buttons (hold Left for drag-and-drop while pointing in air!)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MagicHoldBtn(
                label = "LINKS / ZIEHEN",
                color = SurfaceColors.Green,
                modifier = Modifier.weight(1.4f),
                height = 52.dp,
                onDown = { if (padEnabled) onMouseBtn("left", true) },
                onUp = { if (padEnabled) onMouseBtn("left", false) }
            )
            ActionBtn("MITTE", SurfaceColors.Muted, Modifier.weight(0.75f)) {
                if (padEnabled) onClick("middle")
            }
            ActionBtn("RECHTS", SurfaceColors.Yellow, Modifier.weight(1f)) {
                if (padEnabled) onClick("right")
            }
        }

        // Air-Mouse clutch + quick scroll + double click
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MagicHoldBtn(
                label = if (airHoldActive) "● AIR AKTIV" else "AIR HALTEN",
                color = if (hasGyro) SurfaceColors.Accent else SurfaceColors.Muted,
                modifier = Modifier.weight(1.5f),
                height = 46.dp,
                onDown = { if (padEnabled && hasGyro) airHoldActive = true },
                onUp = { airHoldActive = false }
            )
            ActionBtn("2x", SurfaceColors.Accent) { if (padEnabled) onClick("double") }
            ActionBtn("▲", SurfaceColors.Muted) { if (padEnabled) onScroll(3) }
            ActionBtn("▼", SurfaceColors.Muted) { if (padEnabled) onScroll(-3) }
        }
    }
}

@Composable
private fun MagicHoldBtn(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    onDown: () -> Unit,
    onUp: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val latestDown by rememberUpdatedState(onDown)
    val latestUp by rememberUpdatedState(onUp)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (pressed) color.copy(alpha = 0.42f) else color.copy(alpha = 0.16f),
        border = BorderStroke(1.2.dp, if (pressed) color else color.copy(alpha = 0.55f)),
        modifier = modifier
            .height(height)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    latestDown()
                    waitForUpOrCancellation()
                    pressed = false
                    latestUp()
                }
            }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SurfaceColors.Foreground,
                maxLines = 1
            )
        }
    }
}
