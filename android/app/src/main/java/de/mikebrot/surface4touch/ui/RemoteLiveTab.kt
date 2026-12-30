package de.mikebrot.surface4touch.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mikebrot.surface4touch.model.ScreenDimensions
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun RemoteLiveTab(
    liveStreaming: Boolean,
    highQuality: Boolean,
    frameBytes: ByteArray?,
    screenDims: ScreenDimensions,
    liveMsg: String,
    onToggleLive: () -> Unit,
    onRefreshOnce: () -> Unit,
    onToggleQuality: () -> Unit,
    onTapScreen: (Int, Int, String) -> Unit,
    onQuickAction: (String) -> Unit,
    onTypeText: (String, Boolean) -> Unit
) {
    var tapMode by remember { mutableStateOf("left") }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var lastTapMarker by remember { mutableStateOf<Offset?>(null) }
    var quickText by remember { mutableStateOf("") }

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
            delay(500)
            lastTapMarker = null
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Controls Card
        SurfaceCard(borderColor = if (liveStreaming) SurfaceColors.Green else SurfaceColors.Accent) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "REMOTE LIVE · SURFACE PRO 4",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (liveStreaming) SurfaceColors.Green else SurfaceColors.Accent
                )
                Text(
                    text = if (liveStreaming) "● LIVE" else "⏸ PAUSE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (liveStreaming) SurfaceColors.Green else SurfaceColors.Muted
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn(
                    text = if (liveStreaming) "⏸ Pause" else "▶ Live AN",
                    color = if (liveStreaming) SurfaceColors.Yellow else SurfaceColors.Green,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleLive
                )
                ActionBtn("↻ Bild", SurfaceColors.Accent, onClick = onRefreshOnce)
                ActionBtn(
                    text = if (highQuality) "Scharf" else "Schnell",
                    color = if (highQuality) SurfaceColors.Accent else SurfaceColors.Muted,
                    onClick = onToggleQuality
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("Klick", if (tapMode == "left") SurfaceColors.Green else SurfaceColors.Muted, Modifier.weight(1f)) { tapMode = "left" }
                ActionBtn("2x Klick", if (tapMode == "double") SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) { tapMode = "double" }
                ActionBtn("Rechts", if (tapMode == "right") SurfaceColors.Yellow else SurfaceColors.Muted, Modifier.weight(1f)) { tapMode = "right" }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = liveMsg,
                fontSize = 11.sp,
                color = SurfaceColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Interactive Live Screen Viewport
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceColors.Card,
            border = BorderStroke(1.5.dp, if (liveStreaming) SurfaceColors.Green else SurfaceColors.Border),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { boxSize = it }
                    .pointerInput(decoded, boxSize, screenDims, tapMode) {
                        detectTapGestures { offset ->
                            val bmp = decoded ?: return@detectTapGestures
                            if (boxSize.width <= 0 || boxSize.height <= 0 || bmp.width <= 0 || bmp.height <= 0) return@detectTapGestures
                            val bw = boxSize.width.toFloat()
                            val bh = boxSize.height.toFloat()
                            val iw = bmp.width.toFloat()
                            val ih = bmp.height.toFloat()
                            val scale = minOf(bw / iw, bh / ih)
                            val drawnW = iw * scale
                            val drawnH = ih * scale
                            val offsetX = (bw - drawnW) / 2f
                            val offsetY = (bh - drawnH) / 2f

                            val normX = ((offset.x - offsetX) / drawnW).coerceIn(0f, 1f)
                            val normY = ((offset.y - offsetY) / drawnH).coerceIn(0f, 1f)
                            val targetX = (normX * screenDims.width).roundToInt().coerceIn(0, screenDims.width)
                            val targetY = (normY * screenDims.height).roundToInt().coerceIn(0, screenDims.height)

                            lastTapMarker = Offset(
                                x = offsetX + normX * drawnW,
                                y = offsetY + normY * drawnH
                            )
                            onTapScreen(targetX, targetY, tapMode)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Surface Live Bildschirm",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    lastTapMarker?.let { pt ->
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                color = SurfaceColors.Green,
                                radius = 24f,
                                center = pt,
                                style = Stroke(width = 4f)
                            )
                            drawCircle(
                                color = SurfaceColors.Green.copy(alpha = 0.45f),
                                radius = 8f,
                                center = pt
                            )
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = "LIVE-BILDSCHIRM BEREIT",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = SurfaceColors.Accent
                        )
                        Text(
                            text = "Tippe auf Live AN oder Bild — danach direkt auf den Bildschirm tippen zum Klicken.",
                            fontSize = 12.sp,
                            color = SurfaceColors.Muted
                        )
                    }
                }
            }
        }

        // Quick Controls: Volume, Brightness, Media, Workspaces & Windows
        SurfaceCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionBtn("🔊-", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("vol_down") }
                ActionBtn("🔇", SurfaceColors.Yellow, Modifier.weight(1f)) { onQuickAction("vol_mute") }
                ActionBtn("🔊+", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("vol_up") }
                ActionBtn("☀-", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("bright_dn") }
                ActionBtn("☀+", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("bright_up") }
                ActionBtn("⏯", SurfaceColors.Green, Modifier.weight(1f)) { onQuickAction("media_play") }
            }
            Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionBtn("◀ WS", SurfaceColors.Accent, Modifier.weight(1f)) { onQuickAction("ws_prev") }
                ActionBtn("WS ▶", SurfaceColors.Accent, Modifier.weight(1f)) { onQuickAction("ws_next") }
                ActionBtn("⛶", SurfaceColors.Muted, Modifier.weight(1f)) { onQuickAction("fullscreen") }
                ActionBtn("✕", SurfaceColors.Red, Modifier.weight(1f)) { onQuickAction("close") }
                ActionBtn("🔒", SurfaceColors.Yellow, Modifier.weight(1f)) { onQuickAction("lock") }
                ActionBtn("Super", SurfaceColors.Green, Modifier.weight(1f)) { onQuickAction("menu") }
            }
        }

        // Quick Text Input directly into focused Surface window
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = quickText,
                onValueChange = { quickText = it },
                placeholder = { Text("Direkt auf Live-Bildschirm tippen...", fontSize = 12.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (quickText.isNotEmpty()) {
                        val t = quickText
                        quickText = ""
                        onTypeText(t, true)
                    }
                }),
                modifier = Modifier.weight(1f)
            )
            ActionBtn("↵", SurfaceColors.Green) {
                if (quickText.isNotEmpty()) {
                    val t = quickText
                    quickText = ""
                    onTypeText(t, true)
                }
            }
        }
    }
}
