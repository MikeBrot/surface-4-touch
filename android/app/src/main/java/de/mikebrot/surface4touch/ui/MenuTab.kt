package de.mikebrot.surface4touch.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mikebrot.surface4touch.model.OmarchyMenuItem
import de.mikebrot.surface4touch.model.OmarchyMenuResult

@Composable
fun MenuTab(
    menuResult: OmarchyMenuResult,
    menuQuery: String,
    menuMsg: String,
    showPreview: Boolean,
    previewBytes: ByteArray?,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onTogglePreview: () -> Unit,
    onRefreshPreview: () -> Unit,
    onToggleSuperSpace: () -> Unit,
    onItemTap: (OmarchyMenuItem) -> Unit
) {
    val bitmap = remember(previewBytes) {
        previewBytes?.let {
            try {
                BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SurfaceCard(borderColor = SurfaceColors.Accent) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (menuResult.parent != "root" || menuQuery.isNotBlank()) {
                    ActionBtn("←", SurfaceColors.Accent, onClick = onBack)
                }
                Text(
                    text = if (menuQuery.isNotBlank()) "Suche: $menuQuery" else "OMARCHY · ${menuResult.parentLabel}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = SurfaceColors.Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                ActionBtn(
                    text = if (showPreview) "Vorschau ✕" else "Bild",
                    color = if (showPreview) SurfaceColors.Yellow else SurfaceColors.Muted,
                    onClick = onTogglePreview
                )
                ActionBtn("Super+␣", SurfaceColors.Green, onClick = onToggleSuperSpace)
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = menuQuery,
                onValueChange = onQueryChange,
                placeholder = { Text("Los — Omarchy Menü durchsuchen...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (showPreview && bitmap != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceColors.Border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clickable { onRefreshPreview() }
                ) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "Surface Live-Vorschau",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(text = menuMsg, fontSize = 12.sp, color = SurfaceColors.Green, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(menuResult.items, key = { it.id }) { item ->
                val isMenu = item.kind == "menu" || item.kind == "link"
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = SurfaceColors.Card,
                    border = BorderStroke(1.dp, if (isMenu) SurfaceColors.Accent.copy(alpha = 0.45f) else SurfaceColors.Border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onItemTap(item) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isMenu) "▸" else "●",
                            fontSize = 14.sp,
                            color = if (isMenu) SurfaceColors.Accent else SurfaceColors.Green
                        )
                        Text(
                            text = item.label,
                            fontSize = 14.sp,
                            fontWeight = if (isMenu) FontWeight.SemiBold else FontWeight.Normal,
                            color = SurfaceColors.Foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (isMenu) "›" else "Ausführen",
                            fontSize = 11.sp,
                            color = if (isMenu) SurfaceColors.Accent else SurfaceColors.Muted
                        )
                    }
                }
            }
            if (menuResult.items.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Keine Einträge gefunden oder SSH nicht verbunden.",
                            fontSize = 13.sp,
                            color = SurfaceColors.Muted
                        )
                    }
                }
            }
        }
    }
}
