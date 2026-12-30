package de.mikebrot.surface4touch.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mikebrot.surface4touch.model.AuthPromptInfo
import de.mikebrot.surface4touch.model.LiveStreamSettings
import de.mikebrot.surface4touch.model.ScreenDimensions
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun RemoteLiveTab(
    connectionEnabled: Boolean,
    settings: LiveStreamSettings,
    isFullscreen: Boolean,
    topMinimized: Boolean,
    bottomMinimized: Boolean,
    frameBytes: ByteArray?,
    screenDims: ScreenDimensions,
    liveMsg: String,
    audioMsg: String,
    vibeDraft: String,
    vibeTarget: String,
    vibeRunning: Boolean,
    vibeLastOutput: String,
    authPrompt: AuthPromptInfo?,
    hasSavedSudoPassword: Boolean,
    onEnableConnection: () -> Unit,
    onSettingsChange: (LiveStreamSettings) -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleTopMinimized: () -> Unit,
    onToggleBottomMinimized: () -> Unit,
    onRefreshOnce: () -> Unit,
    onMoveMouseDelta: (Float, Float) -> Unit,
    onClickAtCursor: (String) -> Unit,
    onTapScreen: (Int, Int, String) -> Unit,
    onQuickAction: (String) -> Unit,
    onVibeDraftChange: (String) -> Unit,
    onVibeTargetChange: (String) -> Unit,
    onVibeVoiceClick: () -> Unit,
    onVibeSubmit: (String) -> Unit,
    onOpenManualAuth: () -> Unit,
    onSendAuthPassword: (String) -> Unit,
    onSendSavedSudoPassword: () -> Unit,
    onDismissAuth: () -> Unit
) {
    var showStreamSettings by remember { mutableStateOf(false) }
    var fsOverlayExpanded by remember { mutableStateOf(true) }
    var fsShowBottomBar by remember { mutableStateOf(false) }
    var panZoomMode by remember { mutableStateOf(false) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var lastTapMarker by remember { mutableStateOf<Offset?>(null) }

    val decoded = remember(frameBytes) {
        frameBytes?.let {
            try {
                BitmapFactory.decodeByteArray(it, 0, it.size)
            } catch (_: Throwable) {
                null
            }
        }
    }
    val imageBitmap = remember(decoded) { decoded?.asImageBitmap() }

    LaunchedEffect(lastTapMarker) {
        if (lastTapMarker != null) {
            delay(450)
            lastTapMarker = null
        }
    }

    fun clampPan(nx: Float, ny: Float, z: Float): Pair<Float, Float> {
        if (z <= 1.01f || boxSize.width <= 0 || boxSize.height <= 0) return 0f to 0f
        val maxX = boxSize.width * (z - 1f) / 2f
        val maxY = boxSize.height * (z - 1f) / 2f
        return nx.coerceIn(-maxX, maxX) to ny.coerceIn(-maxY, maxY)
    }

    fun adjustZoom(delta: Float) {
        val nextZ = (zoom + delta).coerceIn(1f, 4f)
        zoom = nextZ
        val (cx, cy) = clampPan(panX, panY, nextZ)
        panX = cx
        panY = cy
    }

    fun resetZoom() {
        zoom = 1f
        panX = 0f
        panY = 0f
        panZoomMode = false
    }

    fun mapOffsetToSurface(offset: Offset): Pair<Int, Int>? {
        val bmp = decoded ?: return null
        if (boxSize.width <= 0 || boxSize.height <= 0 || bmp.width <= 0 || bmp.height <= 0) return null
        val bw = boxSize.width.toFloat()
        val bh = boxSize.height.toFloat()
        val ux = (offset.x - bw / 2f - panX) / zoom + bw / 2f
        val uy = (offset.y - bh / 2f - panY) / zoom + bh / 2f
        val iw = bmp.width.toFloat()
        val ih = bmp.height.toFloat()
        val fitScale = minOf(bw / iw, bh / ih)
        val drawnW = iw * fitScale
        val drawnH = ih * fitScale
        val offsetX = (bw - drawnW) / 2f
        val offsetY = (bh - drawnH) / 2f
        val normX = ((ux - offsetX) / drawnW).coerceIn(0f, 1f)
        val normY = ((uy - offsetY) / drawnH).coerceIn(0f, 1f)
        val tx = (normX * screenDims.width).roundToInt().coerceIn(0, screenDims.width)
        val ty = (normY * screenDims.height).roundToInt().coerceIn(0, screenDims.height)
        return tx to ty
    }

    @Composable
    fun LiveViewport(modifier: Modifier) {
        Surface(
            shape = RoundedCornerShape(if (isFullscreen) 0.dp else 14.dp),
            color = SurfaceColors.Background,
            border = if (isFullscreen) null else BorderStroke(1.5.dp, if (settings.mode == "live") SurfaceColors.Green else SurfaceColors.Border),
            modifier = modifier.clipToBounds()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { boxSize = it }
                    // Natural Touch / Mouse Click Gestures: 1x tap = Left, 2x tap = Double, LongPress = Right
                    .pointerInput(settings.inputMode, panZoomMode, zoom, panX, panY, decoded, boxSize, screenDims) {
                        detectTapGestures(
                            onTap = { offset ->
                                if (panZoomMode) return@detectTapGestures
                                lastTapMarker = offset
                                if (settings.inputMode == "mouse") {
                                    onClickAtCursor("left")
                                } else {
                                    mapOffsetToSurface(offset)?.let { (x, y) ->
                                        onTapScreen(x, y, "left")
                                    }
                                }
                            },
                            onDoubleTap = { offset ->
                                if (panZoomMode) return@detectTapGestures
                                lastTapMarker = offset
                                if (settings.inputMode == "mouse") {
                                    onClickAtCursor("double")
                                } else {
                                    mapOffsetToSurface(offset)?.let { (x, y) ->
                                        onTapScreen(x, y, "double")
                                    }
                                }
                            },
                            onLongPress = { offset ->
                                if (panZoomMode) return@detectTapGestures
                                lastTapMarker = offset
                                if (settings.inputMode == "mouse") {
                                    onClickAtCursor("right")
                                } else {
                                    mapOffsetToSurface(offset)?.let { (x, y) ->
                                        onTapScreen(x, y, "right")
                                    }
                                }
                            }
                        )
                    }
                    // Multi-finger Pinch-to-Zoom + Pan AND 1-finger Mouse Move (no accidental clicks!)
                    .pointerInput(settings.inputMode, panZoomMode) {
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            var dragging = false
                            var totalDragX = 0f
                            var totalDragY = 0f
                            var lastSinglePos = firstDown.position

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break

                                if (pressed.size >= 2) {
                                    // Two-finger pinch-to-zoom & pan
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    if (zoomChange != 1f || panChange != Offset.Zero) {
                                        val nextZ = (zoom * zoomChange).coerceIn(1f, 4f)
                                        zoom = nextZ
                                        val (cx, cy) = clampPan(panX + panChange.x, panY + panChange.y, nextZ)
                                        panX = cx
                                        panY = cy
                                        event.changes.forEach { it.consume() }
                                    }
                                    dragging = true
                                } else {
                                    val ch = pressed.first()
                                    val dx = ch.position.x - lastSinglePos.x
                                    val dy = ch.position.y - lastSinglePos.y
                                    lastSinglePos = ch.position

                                    if (!dragging) {
                                        totalDragX += dx
                                        totalDragY += dy
                                        if (hypot(totalDragX.toDouble(), totalDragY.toDouble()) > slop) {
                                            dragging = true
                                        }
                                    }
                                    if (dragging && (abs(dx) > 0.1f || abs(dy) > 0.1f)) {
                                        if (panZoomMode) {
                                            val (cx, cy) = clampPan(panX + dx, panY + dy, zoom)
                                            panX = cx
                                            panY = cy
                                            ch.consume()
                                        } else if (settings.inputMode == "mouse") {
                                            // Pure mouse pointer movement without triggering any click
                                            onMoveMouseDelta(dx * 2.1f, dy * 2.1f)
                                            ch.consume()
                                        }
                                    }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Surface Live Bildschirm",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = zoom,
                                scaleY = zoom,
                                translationX = panX,
                                translationY = panY
                            )
                    )
                    lastTapMarker?.let { pt ->
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                color = if (settings.inputMode == "mouse") SurfaceColors.Accent else SurfaceColors.Green,
                                radius = 22f,
                                center = pt,
                                style = Stroke(width = 4f)
                            )
                            drawCircle(
                                color = SurfaceColors.Green.copy(alpha = 0.4f),
                                radius = 7f,
                                center = pt
                            )
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = if (connectionEnabled) "REMOTE LIVE BEREIT" else "VERBINDUNG & STREAMING AUS",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (connectionEnabled) SurfaceColors.Accent else SurfaceColors.Red
                        )
                        Text(
                            text = if (connectionEnabled) {
                                "Wischen = Maus · 1x Tippen = Klick · 2x = Doppelklick · Halten = Rechts · 2 Finger = Zoom"
                            } else {
                                "Die Verbindung und das Streaming sind ausgeschaltet."
                            },
                            fontSize = 12.sp,
                            color = SurfaceColors.Muted
                        )
                        if (!connectionEnabled) {
                            ActionBtn(
                                text = "Verbindung & Streaming einschalten",
                                color = SurfaceColors.Green,
                                onClick = onEnableConnection
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun VibeAndQuickBar(compact: Boolean) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionBtn("🔊-", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("vol_down") }
                ActionBtn("🔇", SurfaceColors.Yellow, Modifier.weight(1f)) { onQuickAction("vol_mute") }
                ActionBtn("🔊+", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("vol_up") }
                ActionBtn("☀-", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("bright_dn") }
                ActionBtn("☀+", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("bright_up") }
                ActionBtn("⏯", SurfaceColors.Green, Modifier.weight(1f)) { onQuickAction("media_play") }
            }
            if (!compact) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActionBtn("◀ WS", SurfaceColors.Accent, Modifier.weight(1f)) { onQuickAction("ws_prev") }
                    ActionBtn("WS ▶", SurfaceColors.Accent, Modifier.weight(1f)) { onQuickAction("ws_next") }
                    ActionBtn("⛶", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("fullscreen") }
                    ActionBtn("✕", SurfaceColors.Red, Modifier.weight(1f)) { onQuickAction("close") }
                    ActionBtn("🔑 PW", SurfaceColors.Yellow, Modifier.weight(1f), onClick = onOpenManualAuth)
                    ActionBtn("Super", SurfaceColors.Green, Modifier.weight(1f)) { onQuickAction("menu") }
                }
            }
            // Vibe Term + Antigravity + Voice bridge
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionBtn("Tippen", if (vibeTarget == "type") SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onVibeTargetChange("type")
                }
                ActionBtn("Antigravity", if (vibeTarget == "agy") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onVibeTargetChange("agy")
                }
                ActionBtn("SSH", if (vibeTarget == "ssh") SurfaceColors.Yellow else SurfaceColors.Muted, Modifier.weight(1f)) {
                    onVibeTargetChange("ssh")
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val hint = when (vibeTarget) {
                    "agy" -> "Prompt an Antigravity (Omarchy)..."
                    "ssh" -> "SSH-Befehl auf Omarchy..."
                    else -> "Live ins aktive Surface-Fenster tippen..."
                }
                OutlinedTextField(
                    value = vibeDraft,
                    onValueChange = onVibeDraftChange,
                    placeholder = { Text(hint, fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (vibeDraft.isNotBlank() && !vibeRunning) {
                            val txt = vibeDraft.trim()
                            onVibeDraftChange("")
                            onVibeSubmit(txt)
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "Remote Live Vibe Eingabe" }
                )
                ActionBtn(
                    text = "🎤",
                    color = SurfaceColors.Yellow,
                    enabled = !vibeRunning,
                    modifier = Modifier.semantics { contentDescription = "Remote Live Spracheingabe" },
                    onClick = onVibeVoiceClick
                )
                ActionBtn(
                    text = if (vibeRunning) "..." else "↵",
                    color = SurfaceColors.Green,
                    enabled = !vibeRunning && vibeDraft.isNotBlank(),
                    modifier = Modifier.semantics { contentDescription = "Remote Live Senden" }
                ) {
                    val txt = vibeDraft.trim()
                    onVibeDraftChange("")
                    onVibeSubmit(txt)
                }
            }
            if (vibeLastOutput.isNotBlank()) {
                Text(
                    text = vibeLastOutput,
                    fontSize = 11.sp,
                    color = SurfaceColors.Accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (isFullscreen) {
        // FULLSCREEN LANDSCAPE MODE
        Box(modifier = Modifier.fillMaxSize().background(SurfaceColors.Background)) {
            LiveViewport(modifier = Modifier.fillMaxSize())

            // Floating Top-Right Collapsible Toolbar
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceColors.Card.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, SurfaceColors.Border),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                if (fsOverlayExpanded) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActionBtn("▸", SurfaceColors.Muted) { fsOverlayExpanded = false }
                        ActionBtn(
                            text = if (settings.mode == "live") "Live" else "Standbild",
                            color = if (settings.mode == "live") SurfaceColors.Green else SurfaceColors.Yellow
                        ) {
                            onSettingsChange(settings.copy(mode = if (settings.mode == "live") "still" else "live"))
                        }
                        if (settings.mode == "still") {
                            ActionBtn("↻", SurfaceColors.Accent, onClick = onRefreshOnce)
                        }
                        ActionBtn(
                            text = if (settings.inputMode == "mouse") "Maus" else "Touch",
                            color = if (settings.inputMode == "mouse") SurfaceColors.Accent else SurfaceColors.Green
                        ) {
                            onSettingsChange(settings.copy(inputMode = if (settings.inputMode == "mouse") "touch" else "mouse"))
                        }
                        ActionBtn("-", SurfaceColors.Muted) { adjustZoom(-0.5f) }
                        ActionBtn("${String.format("%.1f", zoom)}x", if (zoom > 1.01f) SurfaceColors.Yellow else SurfaceColors.Muted) {
                            if (zoom > 1.01f) resetZoom() else adjustZoom(0.75f)
                        }
                        ActionBtn("+", SurfaceColors.Muted) { adjustZoom(0.5f) }
                        ActionBtn("Pan", if (panZoomMode) SurfaceColors.Yellow else SurfaceColors.Muted) {
                            panZoomMode = !panZoomMode
                        }
                        ActionBtn(
                            text = if (settings.audioEnabled) "🔊" else "🔇",
                            color = if (settings.audioEnabled) SurfaceColors.Green else SurfaceColors.Muted
                        ) {
                            onSettingsChange(settings.copy(audioEnabled = !settings.audioEnabled))
                        }
                        ActionBtn("🔑", SurfaceColors.Yellow, onClick = onOpenManualAuth)
                        ActionBtn("⌨", if (fsShowBottomBar) SurfaceColors.Accent else SurfaceColors.Muted) {
                            fsShowBottomBar = !fsShowBottomBar
                        }
                        ActionBtn("✕", SurfaceColors.Red, onClick = onToggleFullscreen)
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ActionBtn("◂ Menü", SurfaceColors.Accent) { fsOverlayExpanded = true }
                        ActionBtn("✕", SurfaceColors.Red, onClick = onToggleFullscreen)
                    }
                }
            }

            // Collapsible Bottom Drawer in Fullscreen Landscape
            if (fsShowBottomBar) {
                Surface(
                    shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
                    color = SurfaceColors.Card.copy(alpha = 0.93f),
                    border = BorderStroke(1.dp, SurfaceColors.Border),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { fsShowBottomBar = false },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("▾ STEUERUNG · VIBE & ANTIGRAVITY", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Accent)
                            Text("Tippen zum Minimieren", fontSize = 10.sp, color = SurfaceColors.Muted)
                        }
                        VibeAndQuickBar(compact = true)
                    }
                }
            }
        }
    } else {
        // PORTRAIT MODE WITH MINIMIZABLE TOP & BOTTOM PANELS
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Minimizable Top Control Card
            SurfaceCard(
                borderColor = when {
                    !connectionEnabled -> SurfaceColors.Red
                    settings.mode == "live" -> SurfaceColors.Green
                    else -> SurfaceColors.Accent
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleTopMinimized)
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (if (topMinimized) "▸ " else "▾ ") + "REMOTE LIVE · SURFACE PRO 4",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            !connectionEnabled -> SurfaceColors.Red
                            settings.mode == "live" -> SurfaceColors.Green
                            else -> SurfaceColors.Accent
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (!connectionEnabled) {
                            "○ AUS"
                        } else {
                            (if (settings.mode == "live") "● LIVE" else "⏸ STAND") +
                                (if (settings.audioEnabled) " · 🔊" else "") +
                                (if (zoom > 1.01f) " · ${String.format("%.1f", zoom)}x" else "")
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            !connectionEnabled -> SurfaceColors.Red
                            settings.mode == "live" -> SurfaceColors.Green
                            else -> SurfaceColors.Yellow
                        }
                    )
                }

                if (!topMinimized) {
                    Spacer(Modifier.height(6.dp))
                    // Row 1: Stream mode, Refresh, Fullscreen Landscape, Audio
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ActionBtn(
                            text = if (settings.mode == "live") "● Live" else "Standbild",
                            color = if (settings.mode == "live") SurfaceColors.Green else SurfaceColors.Yellow,
                            modifier = Modifier.weight(1f)
                        ) {
                            onSettingsChange(settings.copy(mode = if (settings.mode == "live") "still" else "live"))
                        }
                        ActionBtn("↻ Bild", SurfaceColors.Accent, onClick = onRefreshOnce)
                        ActionBtn("⛶ Vollbild", SurfaceColors.Accent, onClick = onToggleFullscreen)
                        ActionBtn(
                            text = if (settings.audioEnabled) "🔊 AN" else "🔇 Ton",
                            color = if (settings.audioEnabled) SurfaceColors.Green else SurfaceColors.Muted
                        ) {
                            onSettingsChange(settings.copy(audioEnabled = !settings.audioEnabled))
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    // Row 2: Mouse vs Direct-Touch + Zoom + Settings
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ActionBtn(
                            text = if (settings.inputMode == "mouse") "● Maus" else "Maus",
                            color = if (settings.inputMode == "mouse") SurfaceColors.Accent else SurfaceColors.Muted,
                            modifier = Modifier.weight(1f)
                        ) {
                            panZoomMode = false
                            onSettingsChange(settings.copy(inputMode = "mouse"))
                        }
                        ActionBtn(
                            text = if (settings.inputMode == "touch") "● Direkt-Touch" else "Direkt-Touch",
                            color = if (settings.inputMode == "touch") SurfaceColors.Green else SurfaceColors.Muted,
                            modifier = Modifier.weight(1f)
                        ) {
                            panZoomMode = false
                            onSettingsChange(settings.copy(inputMode = "touch"))
                        }
                        ActionBtn("-", SurfaceColors.Muted) { adjustZoom(-0.5f) }
                        ActionBtn("+", SurfaceColors.Muted) { adjustZoom(0.5f) }
                        ActionBtn(
                            text = "⚙",
                            color = if (showStreamSettings) SurfaceColors.Yellow else SurfaceColors.Muted
                        ) {
                            showStreamSettings = !showStreamSettings
                        }
                    }

                    if (zoom > 1.01f) {
                        Spacer(Modifier.height(5.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ActionBtn("Zoom: ${String.format("%.1f", zoom)}x (Reset)", SurfaceColors.Yellow, Modifier.weight(1f)) {
                                resetZoom()
                            }
                            ActionBtn(if (panZoomMode) "● Ausschnitt schieben" else "Ausschnitt schieben", if (panZoomMode) SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                                panZoomMode = !panZoomMode
                            }
                        }
                    }

                    if (showStreamSettings) {
                        Spacer(Modifier.height(8.dp))
                        Text("STREAMING-GESCHWINDIGKEIT", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Muted)
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("eco" to "Sparsam", "medium" to "Mittel", "fast" to "Schnell", "max" to "Max").forEach { (id, lbl) ->
                                ActionBtn(lbl, if (settings.speed == id) SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) {
                                    onSettingsChange(settings.copy(speed = id))
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("BILDQUALITÄT", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Muted)
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("low" to "Niedrig", "medium" to "Mittel", "high" to "Hoch", "ultra" to "Ultra").forEach { (id, lbl) ->
                                ActionBtn(lbl, if (settings.quality == id) SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                                    onSettingsChange(settings.copy(quality = id))
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("LINUX-AUDIO EINSTELLUNGEN", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Muted)
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("eco" to "22k Mono", "normal" to "44k Stereo", "hd" to "48k HD").forEach { (id, lbl) ->
                                ActionBtn(lbl, if (settings.audioQuality == id) SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                                    onSettingsChange(settings.copy(audioQuality = id))
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("low" to "Puffer: Live", "normal" to "Normal", "stable" to "Stabil").forEach { (id, lbl) ->
                                ActionBtn(lbl, if (settings.audioBuffer == id) SurfaceColors.Yellow else SurfaceColors.Muted, Modifier.weight(1f)) {
                                    onSettingsChange(settings.copy(audioBuffer = id))
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        ActionBtn(
                            text = if (settings.muteSurfaceOnAudio) "✓ Surface stumm bei Handy-Ton: AN" else "○ Surface stumm bei Handy-Ton: AUS",
                            color = if (settings.muteSurfaceOnAudio) SurfaceColors.Green else SurfaceColors.Muted,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            onSettingsChange(settings.copy(muteSurfaceOnAudio = !settings.muteSurfaceOnAudio))
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (audioMsg.isNotBlank() && settings.audioEnabled) "$liveMsg · $audioMsg" else liveMsg,
                        fontSize = 11.sp,
                        color = SurfaceColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Interactive Zoomable Live Screen
            LiveViewport(modifier = Modifier.fillMaxWidth().weight(1f))

            // Minimizable Bottom Controls + Vibe / Antigravity / Voice Bar
            SurfaceCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleBottomMinimized)
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (if (bottomMinimized) "▸ " else "▾ ") + "STEUERUNG · VIBE & ANTIGRAVITY",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = SurfaceColors.Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (bottomMinimized) "Aufklappen" else "Minimieren",
                        fontSize = 11.sp,
                        color = SurfaceColors.Muted
                    )
                }
                if (!bottomMinimized) {
                    Spacer(Modifier.height(6.dp))
                    VibeAndQuickBar(compact = false)
                }
            }
        }
    }

    // Automatic / Manual Linux Admin Password Dialog
    authPrompt?.let { prompt ->
        var pwInput by remember(prompt.address) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismissAuth,
            containerColor = SurfaceColors.Card,
            title = {
                Text(
                    text = "🔑 Linux Admin-Passwort",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = SurfaceColors.Yellow
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = prompt.title.ifBlank { "Passwortabfrage auf Omarchy Linux erkannt." },
                        fontSize = 12.sp,
                        color = SurfaceColors.Foreground
                    )
                    OutlinedTextField(
                        value = pwInput,
                        onValueChange = { pwInput = it },
                        label = { Text("Passwort eingeben") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (hasSavedSudoPassword) {
                        ActionBtn(
                            text = "Gespeichertes Sudo-Passwort senden",
                            color = SurfaceColors.Green,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            onSendSavedSudoPassword()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pwInput.isNotEmpty(),
                    onClick = {
                        val p = pwInput
                        pwInput = ""
                        onSendAuthPassword(p)
                    }
                ) {
                    Text("Senden & OK", color = SurfaceColors.Yellow, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissAuth) {
                    Text("Abbrechen", color = SurfaceColors.Muted)
                }
            }
        )
    }
}
