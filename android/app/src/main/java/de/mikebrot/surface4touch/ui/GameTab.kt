package de.mikebrot.surface4touch.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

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
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("surface4touch", Context.MODE_PRIVATE) }
    val sensorManager = remember(context) {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val hasGyro = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED) != null
    }

    // Gyro Aim modes: "off", "ads" (active while holding ZIELEN), "on" (always active)
    var gyroAimMode by remember { mutableStateOf(prefs.getString("gameGyroMode", "off") ?: "off") }
    var adsHeld by remember { mutableStateOf(false) }
    var gyroBiasX by remember { mutableFloatStateOf(prefs.getFloat("airBiasX", 0f)) }
    var gyroBiasY by remember { mutableFloatStateOf(prefs.getFloat("airBiasY", 0f)) }
    var gyroBiasZ by remember { mutableFloatStateOf(prefs.getFloat("airBiasZ", 0f)) }
    var isCalibrating by remember { mutableStateOf(false) }
    var calibStatus by remember { mutableStateOf("") }

    val gyroAimRunning = padEnabled && hasGyro && (gyroAimMode == "on" || (gyroAimMode == "ads" && adsHeld))

    val latestMoveDelta by rememberUpdatedState(onMoveDelta)
    val latestSens by rememberUpdatedState(gameSens)
    val latestBiasX by rememberUpdatedState(gyroBiasX)
    val latestBiasY by rememberUpdatedState(gyroBiasY)
    val latestBiasZ by rememberUpdatedState(gyroBiasZ)
    val latestIsCalibrating by rememberUpdatedState(isCalibrating)

    LaunchedEffect(calibStatus) {
        if (calibStatus.isNotEmpty() && !isCalibrating) {
            delay(2200)
            calibStatus = ""
        }
    }

    // Shared zero-bias Gyro calibration (persisted for both Game Controller & Air-Mouse)
    DisposableEffect(isCalibrating, sensorManager) {
        if (!isCalibrating || sensorManager == null) {
            onDispose { }
        } else {
            calibStatus = "Handy kurz ruhig halten..."
            val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                ?: sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            var sumWx = 0f
            var sumWy = 0f
            var sumWz = 0f
            var count = 0
            val startMs = SystemClock.elapsedRealtime()

            val calListener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    sumWx += event.values[0]
                    sumWy += event.values[1]
                    sumWz += event.values[2]
                    count++
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    if (elapsed >= 850L && (count >= 10 || elapsed >= 1400L)) {
                        if (count > 0) {
                            gyroBiasX = sumWx / count
                            gyroBiasY = sumWy / count
                            gyroBiasZ = sumWz / count
                            prefs.edit()
                                .putFloat("airBiasX", gyroBiasX)
                                .putFloat("airBiasY", gyroBiasY)
                                .putFloat("airBiasZ", gyroBiasZ)
                                .apply()
                        }
                        isCalibrating = false
                        calibStatus = "✓ Gyro kalibriert"
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }

            if (gyro == null) {
                isCalibrating = false
                calibStatus = "Kein Gyroskop"
                onDispose { }
            } else {
                sensorManager.registerListener(calListener, gyro, SensorManager.SENSOR_DELAY_GAME)
                onDispose {
                    sensorManager.unregisterListener(calListener)
                }
            }
        }
    }

    // Gravity-projected Gyro Aim engine for pinpoint shooter/camera aiming
    DisposableEffect(gyroAimRunning, sensorManager) {
        if (!gyroAimRunning || sensorManager == null) {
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
                                gx = gx * 0.8f + (x / len) * 0.2f
                                gy = gy * 0.8f + (y / len) * 0.2f
                                gz = gz * 0.8f + (z / len) * 0.2f
                            }
                        }

                        Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> {
                            if (latestIsCalibrating) return
                            if (lastTs == 0L) {
                                lastTs = event.timestamp
                                return
                            }
                            val dt = ((event.timestamp - lastTs) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                            lastTs = event.timestamp

                            val wx = event.values[0] - latestBiasX
                            val wy = event.values[1] - latestBiasY
                            val wz = event.values[2] - latestBiasZ

                            val yaw = wx * gx + wy * gy + wz * gz
                            val pitch = wx

                            val deadzone = 0.025f
                            val cy = if (abs(yaw) < deadzone) 0f else yaw
                            val cp = if (abs(pitch) < deadzone) 0f else pitch
                            if (cy == 0f && cp == 0f) return

                            val mag = hypot(cy, cp)
                            val accel = 1f + (mag * 0.25f).coerceAtMost(1.5f)
                            val scale = latestSens * 210f * dt * accel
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
        // Row 1: Pad power + sensitivity + Esc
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

        // Row 2: Gyro-Aim mode cycle (AUS -> ADS bei Zielen -> AN) + Calibration
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ActionBtn(
                text = when {
                    !hasGyro -> "Gyro: N/A"
                    gyroAimMode == "on" -> "● Gyro-Aim: AN"
                    gyroAimMode == "ads" -> "● Gyro: Bei Zielen"
                    else -> "Gyro-Aim: AUS"
                },
                color = when {
                    !hasGyro -> SurfaceColors.Muted
                    gyroAimMode == "on" -> SurfaceColors.Green
                    gyroAimMode == "ads" -> SurfaceColors.Yellow
                    else -> SurfaceColors.Accent
                },
                modifier = Modifier.weight(1.5f),
                enabled = hasGyro,
                onClick = {
                    val next = when (gyroAimMode) {
                        "off" -> "ads"
                        "ads" -> "on"
                        else -> "off"
                    }
                    gyroAimMode = next
                    prefs.edit().putString("gameGyroMode", next).apply()
                }
            )
            ActionBtn(
                text = if (isCalibrating) "Kalib..." else "Kalibrieren",
                color = if (isCalibrating) SurfaceColors.Yellow else SurfaceColors.Green,
                modifier = Modifier.weight(1f),
                enabled = hasGyro && !isCalibrating,
                onClick = { isCalibrating = true }
            )
        }

        // Large Aim / Camera Look Pad (works seamlessly together with Gyro-Aim!)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = when {
                !padEnabled -> SurfaceColors.Red.copy(alpha = 0.08f)
                gyroAimRunning -> SurfaceColors.Green.copy(alpha = 0.12f)
                else -> SurfaceColors.Card
            },
            border = BorderStroke(
                1.5.dp,
                when {
                    !padEnabled -> SurfaceColors.Red
                    isCalibrating -> SurfaceColors.Yellow
                    gyroAimRunning -> SurfaceColors.Green
                    else -> SurfaceColors.Accent
                }
            ),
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
                        text = when {
                            isCalibrating -> "KALIBRIERE GYRO..."
                            calibStatus.isNotEmpty() -> calibStatus
                            !padEnabled -> "PAD AUSGESCHALTET"
                            gyroAimRunning -> "GYRO-AIM AKTIV"
                            gyroAimMode == "ads" -> "AIM PAD · GYRO BEI ZIELEN"
                            else -> "GAMING AIM / LOOK PAD"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            isCalibrating -> SurfaceColors.Yellow
                            calibStatus.startsWith("✓") -> SurfaceColors.Green
                            !padEnabled -> SurfaceColors.Red
                            gyroAimRunning -> SurfaceColors.Green
                            else -> SurfaceColors.Accent
                        }
                    )
                    Text(
                        text = when {
                            isCalibrating -> "Handy 1 Sekunde ruhig halten"
                            gyroAimRunning -> "Handy bewegen zum Zielen · Wischen weiterhin aktiv"
                            gyroAimMode == "ads" -> "ZIELEN gedrückt halten für Gyro-Feinzielen"
                            padEnabled -> "Wischen = Kamera/Maus · Tippen = Feuer"
                            else -> "Oben auf Pad: AUS tippen zum Aktivieren"
                        },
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
                    HoldPad(
                        "ZIELEN",
                        SurfaceColors.Yellow,
                        Modifier.weight(1f),
                        54.dp,
                        {
                            adsHeld = true
                            onMouseBtn("right", true)
                        },
                        {
                            adsHeld = false
                            onMouseBtn("right", false)
                        }
                    )
                }
                HoldPad("SPRUNG (SPACE)", SurfaceColors.Green, Modifier.fillMaxWidth(), 54.dp, { onGameKey("space", true) }, { onGameKey("space", false) })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("R", SurfaceColors.Foreground, Modifier.weight(1f).height(46.dp)) { onGameTap("r") }
                    ActionBtn("F", SurfaceColors.Foreground, Modifier.weight(1f).height(46.dp)) { onGameTap("f") }
                    ActionBtn("STOP", SurfaceColors.Red, Modifier.weight(1f).height(46.dp)) {
                        adsHeld = false
                        onReleaseAll()
                    }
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
    val latestDown by rememberUpdatedState(onDown)
    val latestUp by rememberUpdatedState(onUp)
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
                fontSize = if (label.length <= 2) 16.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (pressed) SurfaceColors.Foreground else color
            )
        }
    }
}
