package de.mikebrot.surface4touch.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mikebrot.surface4touch.model.RemoteFileEntry
import de.mikebrot.surface4touch.model.RemoteFilesResult

@Composable
fun FilesTab(
    filesResult: RemoteFilesResult,
    remoteDir: String,
    fileMsg: String,
    sshUser: String,
    onNavigate: (String) -> Unit,
    onUploadClick: () -> Unit,
    onDownloadFile: (RemoteFileEntry) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SurfaceCard(borderColor = SurfaceColors.Yellow) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("SURFACE DATEIEN (SFTP)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Yellow)
                if (filesResult.diskTotalGb > 0) {
                    Text(
                        text = "${filesResult.diskUsedGb}/${filesResult.diskTotalGb} GB (${filesResult.diskPct}%)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (filesResult.diskPct >= 85) SurfaceColors.Red else SurfaceColors.Foreground
                    )
                }
            }
            if (filesResult.diskTotalGb > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { filesResult.diskPct.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth().height(7.dp),
                    color = when {
                        filesResult.diskPct >= 85 -> SurfaceColors.Red
                        filesResult.diskPct >= 70 -> SurfaceColors.Yellow
                        else -> SurfaceColors.Accent
                    },
                    trackColor = SurfaceColors.CardSoft
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(text = remoteDir, fontSize = 12.sp, color = SurfaceColors.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text = fileMsg, fontSize = 12.sp, color = SurfaceColors.Accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ActionBtn("↑", SurfaceColors.Muted) { onNavigate(filesResult.parent) }
                ActionBtn("Home", SurfaceColors.Muted) { onNavigate("/home/$sshUser") }
                ActionBtn("USB", SurfaceColors.Yellow) { onNavigate(filesResult.mediaDir) }
                ActionBtn("Senden ↑", SurfaceColors.Green, Modifier.weight(1f), onClick = onUploadClick)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(filesResult.items, key = { it.path }) { entry ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceColors.Card,
                    border = BorderStroke(1.dp, if (entry.isDir) SurfaceColors.Yellow.copy(alpha = 0.45f) else SurfaceColors.Border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (entry.isDir) onNavigate(entry.path) else onDownloadFile(entry)
                        }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(text = if (entry.isDir) "📁" else "📄", fontSize = 15.sp)
                        Text(
                            text = entry.name,
                            fontSize = 14.sp,
                            fontWeight = if (entry.isDir) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (entry.isDir) SurfaceColors.Yellow else SurfaceColors.Foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (entry.isDir) "›" else entry.sizeText,
                            fontSize = 12.sp,
                            color = SurfaceColors.Muted
                        )
                    }
                }
            }
            if (filesResult.items.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = filesResult.error.ifBlank { "Ordner ist leer oder Surface offline." },
                            fontSize = 13.sp,
                            color = SurfaceColors.Muted
                        )
                    }
                }
            }
        }
    }
}
