package de.mikebrot.surface4touch.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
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
    onMouseBtn: (String, Boolean) -> Unit,
    onGameKey: (String, Boolean) -> Unit,
    onGameTap: (String) -> Unit,
    onReleaseAll: () -> Unit,
    onNunchuk: (sx: Float?, sy: Float?, tx: Float?, ty: Float?, c: Boolean?, z: Boolean?, shake: Boolean) -> Unit
) {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val hasGyro = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED) != null
    }
    val hasAccel = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null
    }

    // Sub-mode: "magic" (Magic Mouse + Air-Mouse) or "nunchuk" (Wii Nunchuk Simulator)
    var subMode by remember { mutableStateOf("magic") }

    // Persisted Gyro zero-bias & neutral tilt calibration
    val prefs = remember(context) { context.getSharedPreferences("surface4touch", Context.MODE_PRIVATE) }
    var gyroBiasX by remember { mutableFloatStateOf(prefs.getFloat("airBiasX", 0f)) }
    var gyroBiasY by remember { mutableFloatStateOf(prefs.getFloat("airBiasY", 0f)) }
    var gyroBiasZ by remember { mutableFloatStateOf(prefs.getFloat("airBiasZ", 0f)) }
    var neutralTiltX by remember { mutableFloatStateOf(prefs.getFloat("neutralTiltX", 0f)) }
    var neutralTiltZ by remember { mutableFloatStateOf(prefs.getFloat("neutralTiltZ", 0.65f)) }
    var isCalibrating by remember { mutableStateOf(false) }
    var calibStatus by remember { mutableStateOf("") }

    // Magic / Air-Mouse state
    var airToggleOn by remember { mutableStateOf(false) }
    var airHoldActive by remember { mutableStateOf(false) }
    val airRunning = padEnabled && hasGyro && (airToggleOn || airHoldActive)

    // Nunchuk state
    var nunchukOutMode by remember { mutableStateOf("analog") } // "analog", "wasd", "arrows", "mouse"
    var shakeEnabled by remember { mutableStateOf(true) }
    var tiltEnabled by remember { mutableStateOf(false) }
    var stickX by remember { mutableFloatStateOf(0f) }
    var stickY by remember { mutableFloatStateOf(0f) }
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    var shakeFlash by remember { mutableStateOf(false) }

    // Track currently held directional keys for WASD / Arrows mode
    var heldUp by remember { mutableStateOf(false) }
    var heldDown by remember { mutableStateOf(false) }
    var heldLeft by remember { mutableStateOf(false) }
    var heldRight by remember { mutableStateOf(false) }

    val latestMoveDelta by rememberUpdatedState(onMoveDelta)
    val latestSens by rememberUpdatedState(magicSens)
    val latestNunchuk by rememberUpdatedState(onNunchuk)
    val latestGameKey by rememberUpdatedState(onGameKey)
    val latestGameTap by rememberUpdatedState(onGameTap)
    val latestClick by rememberUpdatedState(onClick)
    val latestNunchukOut by rememberUpdatedState(nunchukOutMode)
    val latestSubMode by rememberUpdatedState(subMode)
    val latestShakeEnabled by rememberUpdatedState(shakeEnabled)
    val latestTiltEnabled by rememberUpdatedState(tiltEnabled)
    val latestBiasX by rememberUpdatedState(gyroBiasX)
    val latestBiasY by rememberUpdatedState(gyroBiasY)
    val latestBiasZ by rememberUpdatedState(gyroBiasZ)
    val latestNeutralTiltX by rememberUpdatedState(neutralTiltX)
    val latestNeutralTiltZ by rememberUpdatedState(neutralTiltZ)
    val latestIsCalibrating by rememberUpdatedState(isCalibrating)

    fun syncDigitalDirections(x: Float, y: Float, mode: String) {
        val upKey = if (mode == "wasd") "w" else "up"
        val downKey = if (mode == "wasd") "s" else "down"
        val leftKey = if (mode == "wasd") "a" else "left"
        val rightKey = if (mode == "wasd") "d" else "right"
        val dead = 0.32f
        val wantUp = y < -dead
        val wantDown = y > dead
        val wantLeft = x < -dead
        val wantRight = x > dead

        if (wantUp != heldUp) {
            heldUp = wantUp
            latestGameKey(upKey, wantUp)
        }
        if (wantDown != heldDown) {
            heldDown = wantDown
            latestGameKey(downKey, wantDown)
        }
        if (wantLeft != heldLeft) {
            heldLeft = wantLeft
            latestGameKey(leftKey, wantLeft)
        }
        if (wantRight != heldRight) {
            heldRight = wantRight
            latestGameKey(rightKey, wantRight)
        }
    }

    fun clearDigitalDirections(mode: String) {
        val upKey = if (mode == "wasd") "w" else "up"
        val downKey = if (mode == "wasd") "s" else "down"
        val leftKey = if (mode == "wasd") "a" else "left"
        val rightKey = if (mode == "wasd") "d" else "right"
        if (heldUp) {
            heldUp = false
            latestGameKey(upKey, false)
        }
        if (heldDown) {
            heldDown = false
            latestGameKey(downKey, false)
        }
        if (heldLeft) {
            heldLeft = false
            latestGameKey(leftKey, false)
        }
        if (heldRight) {
            heldRight = false
            latestGameKey(rightKey, false)
        }
    }

    fun triggerNunchukShake() {
        if (!padEnabled) return
        shakeFlash = true
        when (latestNunchukOut) {
            "analog" -> latestNunchuk(null, null, null, null, null, null, true)
            "mouse" -> latestClick("double")
            else -> latestGameTap("space")
        }
    }

    LaunchedEffect(shakeFlash) {
        if (shakeFlash) {
            delay(280)
            shakeFlash = false
        }
    }

    LaunchedEffect(calibStatus) {
        if (calibStatus.isNotEmpty() && !isCalibrating) {
            delay(2400)
            calibStatus = ""
        }
    }

    // Active 0.85s zero-bias Gyro + neutral-angle Gravity calibration routine
    DisposableEffect(isCalibrating, sensorManager) {
        if (!isCalibrating || sensorManager == null) {
            onDispose { }
        } else {
            calibStatus = "Handy kurz ruhig halten..."
            val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                ?: sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            val gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

            var sumWx = 0f
            var sumWy = 0f
            var sumWz = 0f
            var gyroCount = 0
            var sumNx = 0f
            var sumNz = 0f
            var gravCount = 0
            val startMs = SystemClock.elapsedRealtime()

            fun finishCalibration() {
                if (gyroCount > 0) {
                    gyroBiasX = sumWx / gyroCount
                    gyroBiasY = sumWy / gyroCount
                    gyroBiasZ = sumWz / gyroCount
                }
                if (gravCount > 0) {
                    neutralTiltX = sumNx / gravCount
                    neutralTiltZ = sumNz / gravCount
                }
                prefs.edit()
                    .putFloat("airBiasX", gyroBiasX)
                    .putFloat("airBiasY", gyroBiasY)
                    .putFloat("airBiasZ", gyroBiasZ)
                    .putFloat("neutralTiltX", neutralTiltX)
                    .putFloat("neutralTiltZ", neutralTiltZ)
                    .apply()
                isCalibrating = false
                calibStatus = "✓ Kalibriert"
            }

            val calListener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> {
                            sumWx += event.values[0]
                            sumWy += event.values[1]
                            sumWz += event.values[2]
                            gyroCount++
                        }
                        Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                            val x = event.values[0]
                            val y = event.values[1]
                            val z = event.values[2]
                            val len = sqrt(x * x + y * y + z * z)
                            if (len > 1f) {
                                sumNx += x / len
                                sumNz += z / len
                                gravCount++
                            }
                        }
                    }
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    if (elapsed >= 850L && (gyroCount >= 10 || gravCount >= 10 || elapsed >= 1400L)) {
                        finishCalibration()
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }

            if (gyro == null && gravitySensor == null) {
                isCalibrating = false
                calibStatus = "Keine Sensoren"
                onDispose { }
            } else {
                if (gyro != null) {
                    sensorManager.registerListener(calListener, gyro, SensorManager.SENSOR_DELAY_GAME)
                }
                if (gravitySensor != null) {
                    sensorManager.registerListener(calListener, gravitySensor, SensorManager.SENSOR_DELAY_GAME)
                }
                onDispose {
                    sensorManager.unregisterListener(calListener)
                }
            }
        }
    }

    // Continuous cursor glide when Nunchuk output mode is "mouse"
    LaunchedEffect(padEnabled, subMode, nunchukOutMode) {
        if (padEnabled && subMode == "nunchuk" && nunchukOutMode == "mouse") {
            while (true) {
                val sx = stickX
                val sy = stickY
                if (abs(sx) > 0.08f || abs(sy) > 0.08f) {
                    val spd = latestSens * 5.5f
                    latestMoveDelta(sx * spd, sy * spd)
                }
                delay(24)
            }
        }
    }

    // Clean up held keys & analog axes when leaving Nunchuk or disabling pad
    DisposableEffect(Unit) {
        onDispose {
            onReleaseAll()
        }
    }

    val nunchukMotionActive = padEnabled && subMode == "nunchuk" && hasAccel && (shakeEnabled || tiltEnabled)

    // Gyroscope Air-Mouse + Nunchuk Accelerometer (Shake & Tilt) sensor engine
    DisposableEffect(airRunning, nunchukMotionActive, sensorManager) {
        if ((!airRunning && !nunchukMotionActive) || sensorManager == null) {
            onDispose { }
        } else {
            val gyro = if (airRunning) {
                sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                    ?: sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE_UNCALIBRATED)
            } else null
            val gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val linAccelSensor = if (nunchukMotionActive) {
                sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            } else null

            var gx = 0f
            var gy = 0.707f
            var gz = 0.707f
            var gravRawX = 0f
            var gravRawY = 0f
            var gravRawZ = 9.81f
            var lastGyroTs = 0L
            var lastShakeMs = 0L
            var lastTiltSendMs = 0L

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_GRAVITY -> {
                            val x = event.values[0]
                            val y = event.values[1]
                            val z = event.values[2]
                            val len = sqrt(x * x + y * y + z * z)
                            if (len > 1f) {
                                val nx = x / len
                                val ny = y / len
                                val nz = z / len
                                gx = gx * 0.8f + nx * 0.2f
                                gy = gy * 0.8f + ny * 0.2f
                                gz = gz * 0.8f + nz * 0.2f

                                if (latestSubMode == "nunchuk" && latestTiltEnabled) {
                                    // Calibrated neutral holding angle for roll & pitch
                                    val tx = (-(nx - latestNeutralTiltX) * 1.65f).coerceIn(-1f, 1f)
                                    val ty = ((nz - latestNeutralTiltZ) * 1.75f).coerceIn(-1f, 1f)
                                    tiltX = tx
                                    tiltY = ty
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastTiltSendMs >= 45L) {
                                        lastTiltSendMs = now
                                        when (latestNunchukOut) {
                                            "analog" -> latestNunchuk(null, null, tx, ty, null, null, false)
                                            "wasd", "arrows" -> {
                                                if (abs(stickX) < 0.12f && abs(stickY) < 0.12f) {
                                                    syncDigitalDirections(tx, ty, latestNunchukOut)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Sensor.TYPE_LINEAR_ACCELERATION -> {
                            if (latestSubMode == "nunchuk" && latestShakeEnabled) {
                                val mag = sqrt(
                                    event.values[0] * event.values[0] +
                                        event.values[1] * event.values[1] +
                                        event.values[2] * event.values[2]
                                )
                                val now = SystemClock.elapsedRealtime()
                                if (mag > 10.5f && now - lastShakeMs > 380L) {
                                    lastShakeMs = now
                                    triggerNunchukShake()
                                }
                            }
                        }

                        Sensor.TYPE_ACCELEROMETER -> {
                            val x = event.values[0]
                            val y = event.values[1]
                            val z = event.values[2]
                            // High-pass / low-pass gravity separation fallback
                            gravRawX = gravRawX * 0.82f + x * 0.18f
                            gravRawY = gravRawY * 0.82f + y * 0.18f
                            gravRawZ = gravRawZ * 0.82f + z * 0.18f

                            if (gravitySensor == null) {
                                val len = sqrt(gravRawX * gravRawX + gravRawY * gravRawY + gravRawZ * gravRawZ)
                                if (len > 1f) {
                                    val nx = gravRawX / len
                                    val ny = gravRawY / len
                                    val nz = gravRawZ / len
                                    gx = nx
                                    gy = ny
                                    gz = nz
                                    if (latestSubMode == "nunchuk" && latestTiltEnabled) {
                                        val tx = (-(nx - latestNeutralTiltX) * 1.65f).coerceIn(-1f, 1f)
                                        val ty = ((nz - latestNeutralTiltZ) * 1.75f).coerceIn(-1f, 1f)
                                        tiltX = tx
                                        tiltY = ty
                                        val now = SystemClock.elapsedRealtime()
                                        if (now - lastTiltSendMs >= 45L) {
                                            lastTiltSendMs = now
                                            if (latestNunchukOut == "analog") {
                                                latestNunchuk(null, null, tx, ty, null, null, false)
                                            }
                                        }
                                    }
                                }
                            }
                            if (linAccelSensor == null && latestSubMode == "nunchuk" && latestShakeEnabled) {
                                val lx = x - gravRawX
                                val ly = y - gravRawY
                                val lz = z - gravRawZ
                                val mag = sqrt(lx * lx + ly * ly + lz * lz)
                                val now = SystemClock.elapsedRealtime()
                                if (mag > 11.0f && now - lastShakeMs > 380L) {
                                    lastShakeMs = now
                                    triggerNunchukShake()
                                }
                            }
                        }

                        Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> {
                            if (!airRunning || latestIsCalibrating) return
                            if (lastGyroTs == 0L) {
                                lastGyroTs = event.timestamp
                                return
                            }
                            val dt = ((event.timestamp - lastGyroTs) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                            lastGyroTs = event.timestamp

                            val wx = event.values[0] - latestBiasX
                            val wy = event.values[1] - latestBiasY
                            val wz = event.values[2] - latestBiasZ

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
            if (linAccelSensor != null) {
                sensorManager.registerListener(listener, linAccelSensor, SensorManager.SENSOR_DELAY_GAME)
            }
            if (accelSensor != null && (gravitySensor == null || (nunchukMotionActive && linAccelSensor == null))) {
                sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose {
                sensorManager.unregisterListener(listener)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Sub-mode switcher: Magic / Air-Maus vs Wii Nunchuk Controller
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActionBtn(
                text = if (subMode == "magic") "● Magic / Air-Maus" else "Magic / Air-Maus",
                color = if (subMode == "magic") SurfaceColors.Accent else SurfaceColors.Muted,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (subMode != "magic") {
                        clearDigitalDirections(nunchukOutMode)
                        stickX = 0f
                        stickY = 0f
                        subMode = "magic"
                    }
                }
            )
            ActionBtn(
                text = if (subMode == "nunchuk") "● Nunchuk" else "Nunchuk",
                color = if (subMode == "nunchuk") SurfaceColors.Green else SurfaceColors.Muted,
                modifier = Modifier.weight(1f),
                onClick = { subMode = "nunchuk" }
            )
        }

        if (subMode == "magic") {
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

            // Apple Magic Mouse Multi-Touch Surface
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

                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = when {
                                isCalibrating -> "KALIBRIERE SENSOREN..."
                                calibStatus.isNotEmpty() -> calibStatus
                                !padEnabled -> "MAGIC MOUSE AUS"
                                airRunning -> "AIR-MAUS AKTIV"
                                else -> "MAGIC MOUSE"
                            },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                isCalibrating -> SurfaceColors.Yellow
                                calibStatus.startsWith("✓") -> SurfaceColors.Green
                                !padEnabled -> SurfaceColors.Red
                                airRunning -> SurfaceColors.Green
                                else -> SurfaceColors.Accent
                            }
                        )
                        Text(
                            text = when {
                                isCalibrating -> "Handy 1 Sekunde ruhig in Wunschposition halten"
                                airRunning -> "Handy in der Luft bewegen wie eine Fernbedienung"
                                else -> "1 Finger = Maus · 2 Finger = Scroll & Zurück/Vor"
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

            // Thumb mouse buttons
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

            // Air-Mouse clutch + calibration + quick scroll + double click
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                MagicHoldBtn(
                    label = if (airHoldActive) "● AIR AKTIV" else "AIR HALTEN",
                    color = if (hasGyro) SurfaceColors.Accent else SurfaceColors.Muted,
                    modifier = Modifier.weight(1.3f),
                    height = 46.dp,
                    onDown = { if (padEnabled && hasGyro) airHoldActive = true },
                    onUp = { airHoldActive = false }
                )
                ActionBtn(
                    text = if (isCalibrating) "Kalib..." else "Kalibrieren",
                    color = if (isCalibrating) SurfaceColors.Yellow else SurfaceColors.Green,
                    modifier = Modifier.weight(1.1f).height(46.dp),
                    enabled = !isCalibrating && (hasGyro || hasAccel)
                ) { isCalibrating = true }
                ActionBtn("2x", SurfaceColors.Accent, Modifier.height(46.dp)) { if (padEnabled) onClick("double") }
                ActionBtn("▲", SurfaceColors.Muted, Modifier.height(46.dp)) { if (padEnabled) onScroll(3) }
                ActionBtn("▼", SurfaceColors.Muted, Modifier.height(46.dp)) { if (padEnabled) onScroll(-3) }
            }
        } else {
            // ================= WII NUNCHUK CONTROLLER SIMULATOR =================
            // Output mapping selector: Analog Gamepad / WASD / Pfeile / Maus
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    "analog" to "Analog",
                    "wasd" to "WASD",
                    "arrows" to "Pfeile",
                    "mouse" to "Maus"
                ).forEach { (id, lbl) ->
                    ActionBtn(
                        text = if (nunchukOutMode == id) "● $lbl" else lbl,
                        color = if (nunchukOutMode == id) SurfaceColors.Accent else SurfaceColors.Muted,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            clearDigitalDirections(nunchukOutMode)
                            stickX = 0f
                            stickY = 0f
                            nunchukOutMode = id
                        }
                    )
                }
            }

            // Motion & Air-Pointer sensor toggles + Calibration
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionBtn(
                    text = if (airToggleOn && hasGyro) "● Air" else "Air",
                    color = if (airToggleOn && hasGyro) SurfaceColors.Green else SurfaceColors.Muted,
                    modifier = Modifier.weight(0.85f),
                    onClick = { if (hasGyro) airToggleOn = !airToggleOn }
                )
                ActionBtn(
                    text = if (shakeEnabled && hasAccel) "● Shake" else "Shake",
                    color = if (shakeEnabled && hasAccel) SurfaceColors.Yellow else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = { if (hasAccel) shakeEnabled = !shakeEnabled }
                )
                ActionBtn(
                    text = if (tiltEnabled && hasAccel) "● Neigen" else "Neigen",
                    color = if (tiltEnabled && hasAccel) SurfaceColors.Accent else SurfaceColors.Muted,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (hasAccel) {
                            tiltEnabled = !tiltEnabled
                            if (!tiltEnabled) {
                                tiltX = 0f
                                tiltY = 0f
                                clearDigitalDirections(nunchukOutMode)
                                if (nunchukOutMode == "analog") {
                                    onNunchuk(null, null, 0f, 0f, null, null, false)
                                }
                            }
                        }
                    }
                )
                ActionBtn(
                    text = if (isCalibrating) "Kalib..." else "Kalib.",
                    color = if (isCalibrating) SurfaceColors.Yellow else SurfaceColors.Green,
                    modifier = Modifier.weight(0.95f),
                    enabled = !isCalibrating && (hasGyro || hasAccel),
                    onClick = { isCalibrating = true }
                )
            }

            // Large Octagonal Wii Nunchuk Analog Thumbstick
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = when {
                    !padEnabled -> SurfaceColors.Red.copy(alpha = 0.08f)
                    shakeFlash -> SurfaceColors.Yellow.copy(alpha = 0.22f)
                    else -> SurfaceColors.Card
                },
                border = BorderStroke(
                    width = 1.8.dp,
                    color = when {
                        !padEnabled -> SurfaceColors.Red
                        shakeFlash -> SurfaceColors.Yellow
                        else -> SurfaceColors.Green
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(padEnabled, nunchukOutMode) {
                        var lastSendMs = 0L
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!padEnabled) {
                                waitForUpOrCancellation()
                                return@awaitEachGesture
                            }

                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val maxR = (min(size.width, size.height) * 0.36f).coerceAtLeast(48f)

                            fun updateStick(pos: Offset, forceSend: Boolean = false) {
                                val dx = pos.x - cx
                                val dy = pos.y - cy
                                val dist = hypot(dx, dy)
                                val clamped = min(dist, maxR)
                                val nx = if (dist > 0.001f) (dx / dist) * (clamped / maxR) else 0f
                                val ny = if (dist > 0.001f) (dy / dist) * (clamped / maxR) else 0f
                                stickX = nx
                                stickY = ny

                                when (nunchukOutMode) {
                                    "analog" -> {
                                        val now = SystemClock.elapsedRealtime()
                                        if (forceSend || now - lastSendMs >= 33L) {
                                            lastSendMs = now
                                            onNunchuk(nx, ny, null, null, null, null, false)
                                        }
                                    }
                                    "wasd", "arrows" -> syncDigitalDirections(nx, ny, nunchukOutMode)
                                }
                            }

                            updateStick(down.position, forceSend = true)
                            while (true) {
                                val event = awaitPointerEvent()
                                val active = event.changes.firstOrNull { it.pressed } ?: break
                                active.consume()
                                updateStick(active.position)
                            }

                            // Spring back to center on release
                            stickX = 0f
                            stickY = 0f
                            when (nunchukOutMode) {
                                "analog" -> onNunchuk(0f, 0f, null, null, null, null, false)
                                "wasd", "arrows" -> clearDigitalDirections(nunchukOutMode)
                            }
                        }
                    }
            ) {
                Box(Modifier.fillMaxSize().padding(12.dp)) {
                    // Header info
                    Text(
                        text = when {
                            isCalibrating -> "KALIBRIERE — RUHIG HALTEN..."
                            calibStatus.isNotEmpty() -> calibStatus
                            !padEnabled -> "NUNCHUK AUS"
                            shakeFlash -> "⚡ SCHÜTTELN!"
                            else -> "WII NUNCHUK · ${nunchukOutMode.uppercase()}"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            isCalibrating -> SurfaceColors.Yellow
                            calibStatus.startsWith("✓") -> SurfaceColors.Green
                            !padEnabled -> SurfaceColors.Red
                            shakeFlash -> SurfaceColors.Yellow
                            else -> SurfaceColors.Green
                        },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )

                    // Octagonal Gate + Analog Thumbstick Canvas
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val outerR = min(size.width, size.height) * 0.36f
                        val knobR = outerR * 0.34f

                        // Octagonal Wii Nunchuk gate path
                        val octPath = Path()
                        for (i in 0 until 8) {
                            val angle = (i * 45.0 + 22.5) * PI / 180.0
                            val px = center.x + (outerR * cos(angle)).toFloat()
                            val py = center.y + (outerR * sin(angle)).toFloat()
                            if (i == 0) octPath.moveTo(px, py) else octPath.lineTo(px, py)
                        }
                        octPath.close()

                        drawPath(
                            path = octPath,
                            color = SurfaceColors.Accent.copy(alpha = 0.08f)
                        )
                        drawPath(
                            path = octPath,
                            color = SurfaceColors.Accent.copy(alpha = 0.55f),
                            style = Stroke(width = 3f)
                        )

                        // Deadzone circle & crosshair
                        drawCircle(
                            color = SurfaceColors.Border,
                            radius = outerR * 0.28f,
                            center = center,
                            style = Stroke(width = 1.5f)
                        )
                        drawLine(
                            color = SurfaceColors.Border.copy(alpha = 0.6f),
                            start = Offset(center.x - outerR * 0.78f, center.y),
                            end = Offset(center.x + outerR * 0.78f, center.y),
                            strokeWidth = 1.5f
                        )
                        drawLine(
                            color = SurfaceColors.Border.copy(alpha = 0.6f),
                            start = Offset(center.x, center.y - outerR * 0.78f),
                            end = Offset(center.x, center.y + outerR * 0.78f),
                            strokeWidth = 1.5f
                        )

                        // Movable Thumbstick knob
                        val knobCenter = Offset(
                            center.x + stickX * outerR,
                            center.y + stickY * outerR
                        )
                        drawLine(
                            color = SurfaceColors.Green.copy(alpha = 0.55f),
                            start = center,
                            end = knobCenter,
                            strokeWidth = 6f
                        )
                        drawCircle(
                            color = SurfaceColors.Green.copy(alpha = 0.30f),
                            radius = knobR * 1.18f,
                            center = knobCenter
                        )
                        drawCircle(
                            color = SurfaceColors.Green,
                            radius = knobR,
                            center = knobCenter
                        )
                        drawCircle(
                            color = SurfaceColors.Card,
                            radius = knobR * 0.42f,
                            center = knobCenter
                        )
                    }

                    // Bottom telemetry hint
                    Text(
                        text = "Stick ${"%.2f".format(stickX)}, ${"%.2f".format(stickY)}" +
                            if (tiltEnabled) " · Neigung ${"%.1f".format(tiltX)}/${"%.1f".format(tiltY)}" else "",
                        fontSize = 11.sp,
                        color = SurfaceColors.Muted,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }

            // Classic Wii Nunchuk Z & C triggers + Shake & Stop
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MagicHoldBtn(
                    label = "Z-TASTE",
                    color = SurfaceColors.Accent,
                    modifier = Modifier.weight(1.35f),
                    height = 56.dp,
                    onDown = {
                        if (padEnabled) {
                            when (nunchukOutMode) {
                                "analog" -> onNunchuk(null, null, null, null, null, true, false)
                                "mouse" -> onMouseBtn("left", true)
                                "arrows" -> onGameKey("enter", true)
                                else -> onGameKey("shift", true)
                            }
                        }
                    },
                    onUp = {
                        if (padEnabled) {
                            when (nunchukOutMode) {
                                "analog" -> onNunchuk(null, null, null, null, null, false, false)
                                "mouse" -> onMouseBtn("left", false)
                                "arrows" -> onGameKey("enter", false)
                                else -> onGameKey("shift", false)
                            }
                        }
                    }
                )
                MagicHoldBtn(
                    label = "C-TASTE",
                    color = SurfaceColors.Yellow,
                    modifier = Modifier.weight(1.1f),
                    height = 56.dp,
                    onDown = {
                        if (padEnabled) {
                            when (nunchukOutMode) {
                                "analog" -> onNunchuk(null, null, null, null, true, null, false)
                                "mouse" -> onMouseBtn("right", true)
                                else -> onGameKey("c", true)
                            }
                        }
                    },
                    onUp = {
                        if (padEnabled) {
                            when (nunchukOutMode) {
                                "analog" -> onNunchuk(null, null, null, null, false, null, false)
                                "mouse" -> onMouseBtn("right", false)
                                else -> onGameKey("c", false)
                            }
                        }
                    }
                )
                ActionBtn("⚡", SurfaceColors.Green, Modifier.height(56.dp)) {
                    triggerNunchukShake()
                }
                ActionBtn("STOP", SurfaceColors.Red, Modifier.height(56.dp)) {
                    clearDigitalDirections(nunchukOutMode)
                    stickX = 0f
                    stickY = 0f
                    tiltX = 0f
                    tiltY = 0f
                    onReleaseAll()
                }
            }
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
