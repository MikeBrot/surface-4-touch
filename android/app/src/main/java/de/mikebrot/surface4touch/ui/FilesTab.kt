package de.mikebrot.surface4touch.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import de.mikebrot.surface4touch.model.FileClipboard
import de.mikebrot.surface4touch.model.FileClipboardMode
import de.mikebrot.surface4touch.model.FileSortMode
import de.mikebrot.surface4touch.model.RemoteFileEntry
import de.mikebrot.surface4touch.model.RemoteFilesResult
import de.mikebrot.surface4touch.model.StorageVolumeInfo

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilesTab(
    volumes: List<StorageVolumeInfo>,
    activeVolume: StorageVolumeInfo,
    hasLocalStoragePerm: Boolean,
    filesResult: RemoteFilesResult,
    currentDir: String,
    fileMsg: String,
    sshUser: String,
    clipboard: FileClipboard?,
    isBusy: Boolean,
    transferProgress: Float?,
    transferLabel: String,
    textEditorEntry: RemoteFileEntry?,
    textEditorContent: String,
    imagePreviewEntry: RemoteFileEntry?,
    imagePreviewBytes: ByteArray?,
    imagePreviewLoading: Boolean,
    videoStreamEntry: RemoteFileEntry?,
    videoStreamUrl: String?,
    videoStreamMime: String,
    audioStreamEntry: RemoteFileEntry?,
    audioStreamUrl: String?,
    audioStreamMime: String,
    onSelectVolume: (StorageVolumeInfo) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onNavigate: (String) -> Unit,
    onRefresh: () -> Unit,
    onUploadClick: () -> Unit,
    onQuickTransferToOther: (List<RemoteFileEntry>) -> Unit,
    onDownloadFile: (RemoteFileEntry) -> Unit,
    onCopyItems: (List<RemoteFileEntry>) -> Unit,
    onMoveItems: (List<RemoteFileEntry>) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onRenameItem: (RemoteFileEntry, String) -> Unit,
    onDeleteItems: (List<RemoteFileEntry>) -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onOpenTextEditor: (RemoteFileEntry) -> Unit,
    onSaveTextEditor: (RemoteFileEntry, String) -> Unit,
    onCloseTextEditor: () -> Unit,
    onOpenImagePreview: (RemoteFileEntry) -> Unit,
    onCloseImagePreview: () -> Unit,
    onStreamVideo: (RemoteFileEntry) -> Unit,
    onOpenVideoExternal: (String, String) -> Unit,
    onCloseVideoStream: () -> Unit,
    onStreamAudio: (RemoteFileEntry) -> Unit,
    onCloseAudioStream: () -> Unit,
    onExtractArchive: (RemoteFileEntry) -> Unit,
    onCompressItems: (List<RemoteFileEntry>, String) -> Unit,
    onOpenOnSurface: (RemoteFileEntry) -> Unit,
    onExecuteOnSurface: (RemoteFileEntry) -> Unit,
    onOpenLocally: (RemoteFileEntry) -> Unit
) {
    val isRemote = activeVolume.isRemote
    var searchQuery by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(FileSortMode.NAME) }
    var headerCollapsed by remember { mutableStateOf(false) }

    var selectMode by remember { mutableStateOf(false) }
    var selectedPaths by remember(currentDir, activeVolume.id) { mutableStateOf(setOf<String>()) }

    var actionEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var renameEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTargets by remember { mutableStateOf<List<RemoteFileEntry>>(emptyList()) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var createIsDir by remember { mutableStateOf(true) }
    var createName by remember { mutableStateOf("") }
    var showPathDialog by remember { mutableStateOf(false) }
    var pathInput by remember { mutableStateOf(currentDir) }

    val visibleItems = remember(filesResult.items, searchQuery, showHidden, sortMode) {
        val q = searchQuery.trim().lowercase()
        val filtered = filesResult.items.filter { entry ->
            (showHidden || !entry.name.startsWith(".")) &&
                (q.isEmpty() || entry.name.lowercase().contains(q))
        }
        when (sortMode) {
            FileSortMode.NAME -> filtered.sortedWith(
                compareByDescending<RemoteFileEntry> { it.isDir }.thenBy { it.name.lowercase() }
            )
            FileSortMode.SIZE -> filtered.sortedWith(
                compareByDescending<RemoteFileEntry> { it.isDir }
                    .thenByDescending { it.sizeBytes }
                    .thenBy { it.name.lowercase() }
            )
            FileSortMode.DATE -> filtered.sortedWith(
                compareByDescending<RemoteFileEntry> { it.isDir }
                    .thenByDescending { it.modifiedEpoch }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    val selectedEntries = remember(visibleItems, selectedPaths) {
        visibleItems.filter { it.path in selectedPaths }
    }

    val accentColor = if (isRemote) SurfaceColors.Yellow else SurfaceColors.Green

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Header & Multi-Drive Switcher Card
        SurfaceCard(borderColor = accentColor) {
            // Drive Switcher (Surface + Handy + SD-Karte / USB)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                volumes.forEach { vol ->
                    val active = vol.id == activeVolume.id
                    val col = when {
                        active && vol.isRemote -> SurfaceColors.Yellow
                        active && !vol.isRemote -> SurfaceColors.Green
                        else -> SurfaceColors.Muted
                    }
                    ActionBtn(
                        text = if (active) "● ${vol.label}" else vol.label,
                        color = col,
                        enabled = !isBusy,
                        onClick = { onSelectVolume(vol) }
                    )
                }
            }
            if (headerCollapsed) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { headerCollapsed = false }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "▾ $currentDir",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = SurfaceColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Einblenden",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = !headerCollapsed,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isRemote) "SURFACE DATEIMANAGER" else "SPEICHER: ${activeVolume.label.uppercase()}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val spaceSummary = buildString {
                            if (filesResult.diskFreeText.isNotBlank()) append(filesResult.diskFreeText)
                            if (filesResult.diskTotalGb > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${filesResult.diskUsedGb}/${filesResult.diskTotalGb} GB")
                            }
                        }
                        if (spaceSummary.isNotBlank()) {
                            Text(
                                text = spaceSummary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (filesResult.diskPct >= 85) SurfaceColors.Red else SurfaceColors.Foreground,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    if (filesResult.diskTotalGb > 0) {
                        Spacer(Modifier.height(5.dp))
                        LinearProgressIndicator(
                            progress = { filesResult.diskPct.coerceIn(0, 100) / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = when {
                                filesResult.diskPct >= 85 -> SurfaceColors.Red
                                filesResult.diskPct >= 70 -> SurfaceColors.Yellow
                                else -> accentColor
                            },
                            trackColor = SurfaceColors.CardSoft
                        )
                    }
                    if (!isRemote && !hasLocalStoragePerm) {
                        Spacer(Modifier.height(6.dp))
                        ActionBtn(
                            text = "Dateizugriff für Handy & SD-Karte erlauben",
                            color = SurfaceColors.Yellow,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onRequestStoragePermission
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SurfaceColors.CardSoft,
                            border = BorderStroke(1.dp, SurfaceColors.Border),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    pathInput = currentDir
                                    showPathDialog = true
                                }
                        ) {
                            Text(
                                text = currentDir,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = SurfaceColors.Foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        ActionBtn("↻", SurfaceColors.Muted, enabled = !isBusy, onClick = onRefresh)
                    }
                    if (transferProgress != null) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { transferProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = SurfaceColors.Green,
                            trackColor = SurfaceColors.CardSoft
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${(transferProgress.coerceIn(0f, 1f) * 100).toInt()}% · $transferLabel",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SurfaceColors.Green,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isBusy) "Arbeite..." else fileMsg,
                            fontSize = 12.sp,
                            color = if (isBusy) SurfaceColors.Yellow else SurfaceColors.Accent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Navigation & Create/Upload Row
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ActionBtn("↑", SurfaceColors.Muted, enabled = !isBusy) { onNavigate(filesResult.parent) }
                        if (isRemote) {
                            ActionBtn("Home", SurfaceColors.Muted, enabled = !isBusy) { onNavigate("/home/$sshUser") }
                            ActionBtn("USB", SurfaceColors.Yellow, enabled = !isBusy) { onNavigate(filesResult.mediaDir) }
                        } else {
                            ActionBtn("Start", SurfaceColors.Muted, enabled = !isBusy) { onNavigate(activeVolume.rootPath) }
                            ActionBtn("Downloads", SurfaceColors.Accent, enabled = !isBusy) {
                                onNavigate("${activeVolume.rootPath}/Download")
                            }
                        }
                        ActionBtn("+ Neu", SurfaceColors.Accent, enabled = !isBusy) {
                            createIsDir = true
                            createName = ""
                            showCreateDialog = true
                        }
                        if (isRemote) {
                            ActionBtn("Hoch ↑", SurfaceColors.Green, Modifier.weight(1f), enabled = !isBusy, onClick = onUploadClick)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // Search, Sort, Hidden, Select-Mode Row
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Suchen...", fontSize = 12.sp) },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 13.sp, color = SurfaceColors.Foreground),
                            modifier = Modifier.weight(1f)
                        )
                        val sortLabel = when (sortMode) {
                            FileSortMode.NAME -> "A-Z"
                            FileSortMode.SIZE -> "Größe"
                            FileSortMode.DATE -> "Datum"
                        }
                        ActionBtn(sortLabel, SurfaceColors.Muted) {
                            sortMode = when (sortMode) {
                                FileSortMode.NAME -> FileSortMode.SIZE
                                FileSortMode.SIZE -> FileSortMode.DATE
                                FileSortMode.DATE -> FileSortMode.NAME
                            }
                        }
                        ActionBtn(".*", if (showHidden) SurfaceColors.Accent else SurfaceColors.Muted) {
                            showHidden = !showHidden
                        }
                        ActionBtn("☑", if (selectMode) SurfaceColors.Green else SurfaceColors.Muted) {
                            selectMode = !selectMode
                            if (!selectMode) selectedPaths = emptySet()
                        }
                    }
                }
            }
        }

        // Unified Cross-Drive Clipboard Paste Banner
        if (clipboard != null) {
            val isMove = clipboard.mode == FileClipboardMode.MOVE
            val bannerColor = if (isMove) SurfaceColors.Yellow else SurfaceColors.Green
            val srcTag = if (clipboard.fromRemote) "Surface" else "Handy/SD"
            val dstTag = if (isRemote) "Surface" else activeVolume.label
            val summary = if (clipboard.items.size == 1) {
                val n = clipboard.items.first().name
                if (isMove) "✂ $srcTag → $dstTag verschieben: $n" else "📋 $srcTag → $dstTag kopieren: $n"
            } else {
                val count = clipboard.items.size
                if (isMove) "✂ $count Elemente ($srcTag → $dstTag) verschieben" else "📋 $count Elemente ($srcTag → $dstTag) kopieren"
            }
            SurfaceCard(borderColor = bannerColor, backgroundColor = bannerColor.copy(alpha = 0.10f)) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = bannerColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionBtn("Hier einfügen", bannerColor, Modifier.weight(1f), enabled = !isBusy, onClick = onPasteHere)
                    ActionBtn("Abbrechen", SurfaceColors.Red, enabled = !isBusy, onClick = onClearClipboard)
                }
            }
        }

        // Multi-Select Action Bar
        if (selectMode) {
            SurfaceCard(borderColor = SurfaceColors.Accent, backgroundColor = SurfaceColors.Accent.copy(alpha = 0.08f)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedEntries.size} ausgewählt",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SurfaceColors.Accent
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val allSelected = visibleItems.isNotEmpty() && selectedEntries.size == visibleItems.size
                        ActionBtn(if (allSelected) "Keine" else "Alle", SurfaceColors.Muted) {
                            selectedPaths = if (allSelected) emptySet() else visibleItems.map { it.path }.toSet()
                        }
                        ActionBtn("Fertig", SurfaceColors.Muted) {
                            selectMode = false
                            selectedPaths = emptySet()
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ActionBtn("Kopieren", SurfaceColors.Green, Modifier.weight(1f), enabled = selectedEntries.isNotEmpty() && !isBusy) {
                        onCopyItems(selectedEntries)
                        selectMode = false
                        selectedPaths = emptySet()
                    }
                    ActionBtn("Verschieben", SurfaceColors.Yellow, Modifier.weight(1f), enabled = selectedEntries.isNotEmpty() && !isBusy) {
                        onMoveItems(selectedEntries)
                        selectMode = false
                        selectedPaths = emptySet()
                    }
                    ActionBtn("ZIP", SurfaceColors.Accent, enabled = selectedEntries.isNotEmpty() && !isBusy) {
                        val defaultName = if (selectedEntries.size == 1) selectedEntries.first().name else "archiv"
                        onCompressItems(selectedEntries, "$defaultName.zip")
                        selectMode = false
                        selectedPaths = emptySet()
                    }
                    ActionBtn("Löschen", SurfaceColors.Red, Modifier.weight(1f), enabled = selectedEntries.isNotEmpty() && !isBusy) {
                        deleteTargets = selectedEntries
                    }
                }
                Spacer(Modifier.height(5.dp))
                ActionBtn(
                    text = if (isRemote) "→ Direkt aufs Handy kopieren" else "→ Direkt aufs Surface senden",
                    color = if (isRemote) SurfaceColors.Green else SurfaceColors.Yellow,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = selectedEntries.isNotEmpty() && !isBusy
                ) {
                    val items = selectedEntries
                    selectMode = false
                    selectedPaths = emptySet()
                    onQuickTransferToOther(items)
                }
            }
        }

        // File & Folder List (double-tap free area collapses/expands the top header)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { headerCollapsed = !headerCollapsed })
                }
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Classic "." (current folder / refresh) and ".." (leave folder / parent) entries
                item(key = "__nav_dot__") {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceColors.CardSoft,
                        border = BorderStroke(1.dp, SurfaceColors.Border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isBusy) { onRefresh() }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = "📁", fontSize = 15.sp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ".",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = accentColor
                                )
                                Text(
                                    text = "Aktueller Ordner · aktualisieren",
                                    fontSize = 11.sp,
                                    color = SurfaceColors.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("↻", fontSize = 13.sp, color = SurfaceColors.Muted)
                        }
                    }
                }
                item(key = "__nav_dotdot__") {
                    val canGoUp = filesResult.parent.isNotBlank() && filesResult.parent != currentDir
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceColors.CardSoft,
                        border = BorderStroke(
                            1.dp,
                            if (canGoUp) accentColor.copy(alpha = 0.50f) else SurfaceColors.Border
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isBusy && canGoUp) { onNavigate(filesResult.parent) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = "📁", fontSize = 15.sp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "..",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (canGoUp) accentColor else SurfaceColors.Muted
                                )
                                Text(
                                    text = if (canGoUp) "Ordner verlassen → ${filesResult.parent}" else "Stammverzeichnis",
                                    fontSize = 11.sp,
                                    color = SurfaceColors.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (canGoUp) {
                                Text("↑", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = accentColor)
                            }
                        }
                    }
                }
                items(visibleItems, key = { it.path }) { entry ->
                    val isSelected = entry.path in selectedPaths
                    val borderCol = when {
                        isSelected -> SurfaceColors.Accent
                        entry.isDir -> accentColor.copy(alpha = 0.45f)
                        else -> SurfaceColors.Border
                    }
                    val bgCol = if (isSelected) SurfaceColors.Accent.copy(alpha = 0.14f) else SurfaceColors.Card
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = bgCol,
                        border = BorderStroke(1.dp, borderCol),
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (selectMode) {
                                        selectedPaths = if (isSelected) {
                                            selectedPaths - entry.path
                                        } else {
                                            selectedPaths + entry.path
                                        }
                                    } else if (entry.isDir) {
                                        onNavigate(entry.path)
                                    } else if (isVideoFileName(entry.name)) {
                                        onStreamVideo(entry)
                                    } else if (isAudioFileName(entry.name)) {
                                        onStreamAudio(entry)
                                    } else if (isImageFileName(entry.name)) {
                                        onOpenImagePreview(entry)
                                    } else {
                                        actionEntry = entry
                                    }
                                },
                                onLongClick = {
                                    selectMode = true
                                    selectedPaths = selectedPaths + entry.path
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (selectMode) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { checked ->
                                        selectedPaths = if (checked) selectedPaths + entry.path else selectedPaths - entry.path
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = SurfaceColors.Accent,
                                        uncheckedColor = SurfaceColors.Muted
                                    )
                                )
                            } else {
                                val icon = when {
                                    entry.isDir -> "📁"
                                    isVideoFileName(entry.name) -> "🎬"
                                    isAudioFileName(entry.name) -> "🎵"
                                    isImageFileName(entry.name) -> "🖼"
                                    isArchiveFileName(entry.name) -> "📦"
                                    else -> "📄"
                                }
                                Text(text = icon, fontSize = 16.sp)
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.name,
                                    fontSize = 14.sp,
                                    fontWeight = if (entry.isDir) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (entry.isDir) accentColor else SurfaceColors.Foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaParts = buildList {
                                    if (!entry.isDir && entry.sizeText.isNotBlank()) add(entry.sizeText)
                                    if (entry.modifiedText.isNotBlank()) add(entry.modifiedText)
                                    if (entry.permissions.isNotBlank()) add(entry.permissions)
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        fontSize = 11.sp,
                                        color = SurfaceColors.Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (!selectMode) {
                                ActionBtn("⋮", SurfaceColors.Muted, enabled = !isBusy) {
                                    actionEntry = entry
                                }
                            }
                        }
                    }
                }
                if (visibleItems.isEmpty()) {
                    item {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures(onDoubleTap = { headerCollapsed = !headerCollapsed })
                                }
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    filesResult.error.isNotBlank() -> filesResult.error
                                    searchQuery.isNotBlank() -> "Keine Treffer für \"$searchQuery\""
                                    filesResult.items.isNotEmpty() && !showHidden -> "Nur versteckte Dateien vorhanden (.* aktivieren)"
                                    isRemote -> "Ordner ist leer oder Surface offline."
                                    else -> "Ordner ist leer."
                                },
                                fontSize = 13.sp,
                                color = SurfaceColors.Muted
                            )
                        }
                    }
                } else {
                    // Trailing free-space target so double-tap works even on full folders
                    item(key = "__free_space__") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures(onDoubleTap = { headerCollapsed = !headerCollapsed })
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (headerCollapsed) "Doppeltipp hier: Kopfzeile einblenden" else "Doppeltipp hier: Kopfzeile minimieren",
                                fontSize = 10.sp,
                                color = SurfaceColors.Muted.copy(alpha = 0.55f)
                            )
                        }
                    }
                }
            }
        }
    }

    // Item Action Dialog
    actionEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { actionEntry = null },
            containerColor = SurfaceColors.Card,
            title = {
                Text(
                    text = (if (entry.isDir) "📁 " else "📄 ") + entry.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = SurfaceColors.Foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = entry.path,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = SurfaceColors.Muted
                    )
                    val info = buildList {
                        add(if (entry.isDir) "Ordner" else "Datei (${entry.sizeText.ifBlank { "0 B" }})")
                        if (entry.modifiedText.isNotBlank()) add(entry.modifiedText)
                        if (entry.permissions.isNotBlank()) add(entry.permissions)
                    }.joinToString(" · ")
                    Text(text = info, fontSize = 12.sp, color = SurfaceColors.Accent)

                    Spacer(Modifier.height(4.dp))
                    if (entry.isDir) {
                        ActionBtn("Ordner hier öffnen", accentColor, Modifier.fillMaxWidth()) {
                            actionEntry = null
                            onNavigate(entry.path)
                        }
                        if (isRemote) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ActionBtn("▶ Auf Surface", SurfaceColors.Green, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onOpenOnSurface(entry)
                                }
                                ActionBtn("⌘ Terminal dort", SurfaceColors.Accent, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onExecuteOnSurface(entry)
                                }
                            }
                        }
                        ActionBtn(
                            text = if (isRemote) "→ Ordner aufs Handy kopieren" else "→ Ordner aufs Surface senden",
                            color = if (isRemote) SurfaceColors.Green else SurfaceColors.Yellow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            actionEntry = null
                            onQuickTransferToOther(listOf(entry))
                        }
                    } else {
                        if (isRemote) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ActionBtn("▶ Auf Surface öffnen", SurfaceColors.Green, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onOpenOnSurface(entry)
                                }
                                ActionBtn("⌘ Ausführen", SurfaceColors.Yellow, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onExecuteOnSurface(entry)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ActionBtn("→ Aufs Handy", SurfaceColors.Accent, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onQuickTransferToOther(listOf(entry))
                                }
                                ActionBtn("Downloads", SurfaceColors.Muted) {
                                    actionEntry = null
                                    onDownloadFile(entry)
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ActionBtn("▶ Auf Handy öffnen", SurfaceColors.Green, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onOpenLocally(entry)
                                }
                                ActionBtn("→ Aufs Surface", SurfaceColors.Yellow, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onQuickTransferToOther(listOf(entry))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isVideoFileName(entry.name)) {
                                ActionBtn("🎬 Streamen", SurfaceColors.Green, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onStreamVideo(entry)
                                }
                            } else if (isAudioFileName(entry.name)) {
                                ActionBtn("🎵 Streamen", SurfaceColors.Green, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onStreamAudio(entry)
                                }
                            } else if (isImageFileName(entry.name)) {
                                ActionBtn("🖼 Stream / Vorschau", SurfaceColors.Green, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onOpenImagePreview(entry)
                                }
                            } else if (isArchiveFileName(entry.name)) {
                                ActionBtn("📦 Entpacken", SurfaceColors.Yellow, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onExtractArchive(entry)
                                }
                            } else if (entry.sizeBytes <= 131072L) {
                                ActionBtn("Text/Editor", SurfaceColors.Accent, Modifier.weight(1f)) {
                                    actionEntry = null
                                    onOpenTextEditor(entry)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionBtn("Kopieren", SurfaceColors.Green, Modifier.weight(1f)) {
                            actionEntry = null
                            onCopyItems(listOf(entry))
                        }
                        ActionBtn("Verschieben", SurfaceColors.Yellow, Modifier.weight(1f)) {
                            actionEntry = null
                            onMoveItems(listOf(entry))
                        }
                        ActionBtn("📦 ZIP", SurfaceColors.Accent) {
                            actionEntry = null
                            onCompressItems(listOf(entry), "${entry.name}.zip")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionBtn("Umbenennen", SurfaceColors.Muted, Modifier.weight(1f)) {
                            actionEntry = null
                            renameEntry = entry
                            renameText = entry.name
                        }
                        ActionBtn("Löschen", SurfaceColors.Red, Modifier.weight(1f)) {
                            actionEntry = null
                            deleteTargets = listOf(entry)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionEntry = null }) {
                    Text("Schließen", color = SurfaceColors.Muted)
                }
            }
        )
    }

    // Rename Dialog
    renameEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { renameEntry = null },
            containerColor = SurfaceColors.Card,
            title = { Text("Umbenennen", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Foreground) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Neuer Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameText.trim().isNotEmpty(),
                    onClick = {
                        val target = entry
                        val nextName = renameText.trim()
                        renameEntry = null
                        onRenameItem(target, nextName)
                    }
                ) {
                    Text("Speichern", color = SurfaceColors.Green, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameEntry = null }) {
                    Text("Abbrechen", color = SurfaceColors.Muted)
                }
            }
        )
    }

    // Delete Confirmation Dialog
    if (deleteTargets.isNotEmpty()) {
        val where = if (isRemote) "auf dem Surface" else "auf ${activeVolume.label}"
        val msg = if (deleteTargets.size == 1) {
            "\"${deleteTargets.first().name}\" wirklich endgültig $where löschen?"
        } else {
            "${deleteTargets.size} ausgewählte Einträge wirklich endgültig $where löschen?"
        }
        AlertDialog(
            onDismissRequest = { deleteTargets = emptyList() },
            containerColor = SurfaceColors.Card,
            title = { Text("Löschen bestätigen", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Red) },
            text = { Text(msg, fontSize = 13.sp, color = SurfaceColors.Foreground) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val items = deleteTargets
                        deleteTargets = emptyList()
                        selectMode = false
                        selectedPaths = emptySet()
                        onDeleteItems(items)
                    }
                ) {
                    Text("Löschen", color = SurfaceColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargets = emptyList() }) {
                    Text("Abbrechen", color = SurfaceColors.Muted)
                }
            }
        )
    }

    // Create New Folder / File Dialog
    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = SurfaceColors.Card,
            title = { Text("Neu erstellen", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Foreground) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionBtn("Ordner", if (createIsDir) SurfaceColors.Yellow else SurfaceColors.Muted, Modifier.weight(1f)) {
                            createIsDir = true
                        }
                        ActionBtn("Datei", if (!createIsDir) SurfaceColors.Accent else SurfaceColors.Muted, Modifier.weight(1f)) {
                            createIsDir = false
                        }
                    }
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it },
                        label = { Text(if (createIsDir) "Ordnername" else "Dateiname") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = createName.trim().isNotEmpty(),
                    onClick = {
                        val n = createName.trim()
                        val isDir = createIsDir
                        showCreateDialog = false
                        if (isDir) onCreateFolder(n) else onCreateFile(n)
                    }
                ) {
                    Text("Erstellen", color = SurfaceColors.Green, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Abbrechen", color = SurfaceColors.Muted)
                }
            }
        )
    }

    // Direct Path Jump Dialog
    if (showPathDialog) {
        AlertDialog(
            onDismissRequest = { showPathDialog = false },
            containerColor = SurfaceColors.Card,
            title = { Text("Zu Pfad wechseln", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SurfaceColors.Foreground) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pathInput,
                        onValueChange = { pathInput = it },
                        label = { Text(if (isRemote) "Pfad auf dem Surface" else "Pfad auf ${activeVolume.label}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (isRemote) {
                            ActionBtn("/", SurfaceColors.Muted, Modifier.weight(1f)) { pathInput = "/" }
                            ActionBtn("/etc", SurfaceColors.Muted, Modifier.weight(1f)) { pathInput = "/etc" }
                            ActionBtn("/tmp", SurfaceColors.Muted, Modifier.weight(1f)) { pathInput = "/tmp" }
                        } else {
                            ActionBtn("Start", SurfaceColors.Muted, Modifier.weight(1f)) { pathInput = activeVolume.rootPath }
                            ActionBtn("Download", SurfaceColors.Muted, Modifier.weight(1f)) { pathInput = "${activeVolume.rootPath}/Download" }
                            ActionBtn("DCIM", SurfaceColors.Muted, Modifier.weight(1f)) { pathInput = "${activeVolume.rootPath}/DCIM" }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pathInput.trim().isNotEmpty(),
                    onClick = {
                        val next = pathInput.trim()
                        showPathDialog = false
                        onNavigate(next)
                    }
                ) {
                    Text("Öffnen", color = SurfaceColors.Accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPathDialog = false }) {
                    Text("Abbrechen", color = SurfaceColors.Muted)
                }
            }
        )
    }

    // Text Viewer / Editor Dialog
    textEditorEntry?.let { entry ->
        var editBuf by remember(entry.path, textEditorContent) { mutableStateOf(textEditorContent) }
        AlertDialog(
            onDismissRequest = onCloseTextEditor,
            containerColor = SurfaceColors.Card,
            title = {
                Text(
                    text = entry.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = SurfaceColors.Foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                OutlinedTextField(
                    value = editBuf,
                    onValueChange = { editBuf = it },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = SurfaceColors.Foreground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 380.dp)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = { onSaveTextEditor(entry, editBuf) }
                ) {
                    Text("Speichern", color = SurfaceColors.Green, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onCloseTextEditor) {
                    Text("Schließen", color = SurfaceColors.Muted)
                }
            }
        )
    }

    // Fullscreen Zoomable Image Stream Viewer
    imagePreviewEntry?.let { entry ->
        val folderImages = remember(visibleItems) {
            visibleItems.filter { !it.isDir && isImageFileName(it.name) }
        }
        val currentIdx = folderImages.indexOfFirst { it.path == entry.path }
        val imgBmp = remember(imagePreviewBytes) {
            imagePreviewBytes?.let { decodeSampledBitmap(it, 2048) }?.asImageBitmap()
        }
        var scale by remember(entry.path) { mutableFloatStateOf(1f) }
        var offset by remember(entry.path) { mutableStateOf(Offset.Zero) }

        Dialog(
            onDismissRequest = onCloseImagePreview,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0D14))
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🖼 ${entry.name}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = SurfaceColors.Foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isRemote) {
                        ActionBtn("Surface", SurfaceColors.Accent) {
                            onCloseImagePreview()
                            onOpenOnSurface(entry)
                        }
                    } else {
                        ActionBtn("App", SurfaceColors.Accent) {
                            onCloseImagePreview()
                            onOpenLocally(entry)
                        }
                    }
                    ActionBtn("✕", SurfaceColors.Red, onClick = onCloseImagePreview)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .pointerInput(entry.path) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(entry.path) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale > 1.02f) offset + pan else Offset.Zero
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        imagePreviewLoading -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(color = SurfaceColors.Accent, modifier = Modifier.size(36.dp))
                                Text("Streame Bild...", fontSize = 13.sp, color = SurfaceColors.Muted)
                            }
                        }
                        imgBmp != null -> {
                            Image(
                                bitmap = imgBmp,
                                contentDescription = entry.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = scale,
                                        scaleY = scale,
                                        translationX = offset.x,
                                        translationY = offset.y
                                    )
                            )
                        }
                        else -> {
                            Text("Bild konnte nicht gestreamt werden.", fontSize = 13.sp, color = SurfaceColors.Red)
                        }
                    }
                }
                if (folderImages.size > 1 && currentIdx >= 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActionBtn("◀ Zurück", SurfaceColors.Muted, enabled = currentIdx > 0) {
                            if (currentIdx > 0) onOpenImagePreview(folderImages[currentIdx - 1])
                        }
                        Text(
                            text = "${currentIdx + 1} / ${folderImages.size}",
                            fontSize = 12.sp,
                            color = SurfaceColors.Muted
                        )
                        ActionBtn("Weiter ▶", SurfaceColors.Muted, enabled = currentIdx < folderImages.lastIndex) {
                            if (currentIdx < folderImages.lastIndex) onOpenImagePreview(folderImages[currentIdx + 1])
                        }
                    }
                }
            }
        }
    }

    // Fullscreen Video Stream Player with Custom Touch Overlay
    if (videoStreamEntry != null && videoStreamUrl != null) {
        val entry = videoStreamEntry
        val url = videoStreamUrl
        val folderVideos = remember(visibleItems) {
            visibleItems.filter { !it.isDir && isVideoFileName(it.name) }
        }
        val videoIdx = folderVideos.indexOfFirst { it.path == entry.path }

        var buffering by remember(url) { mutableStateOf(true) }
        var streamError by remember(url) { mutableStateOf<String?>(null) }
        var showOverlay by remember(url) { mutableStateOf(true) }
        var overlayTouchTick by remember(url) { mutableIntStateOf(0) }
        var isPlaying by remember(url) { mutableStateOf(false) }
        var positionMs by remember(url) { mutableLongStateOf(0L) }
        var durationMs by remember(url) { mutableLongStateOf(0L) }
        var isSeeking by remember(url) { mutableStateOf(false) }
        var seekDraftMs by remember(url) { mutableFloatStateOf(0f) }
        var isMuted by remember(url) { mutableStateOf(false) }
        var playbackSpeed by remember(url) { mutableFloatStateOf(1.0f) }
        var videoViewRef by remember(url) { mutableStateOf<VideoView?>(null) }
        var mediaPlayerRef by remember(url) { mutableStateOf<MediaPlayer?>(null) }

        // Poll current position while playing
        LaunchedEffect(url, videoViewRef) {
            while (true) {
                val vv = videoViewRef
                if (vv != null && !isSeeking) {
                    try {
                        val d = vv.duration.toLong()
                        if (d > 0L) durationMs = d
                        val p = vv.currentPosition.toLong()
                        if (p >= 0L) positionMs = p
                        isPlaying = vv.isPlaying
                    } catch (_: Throwable) {
                    }
                }
                delay(350)
            }
        }

        // Auto-hide overlay after 3.5s while playing
        LaunchedEffect(showOverlay, isPlaying, overlayTouchTick, isSeeking) {
            if (showOverlay && isPlaying && !isSeeking && streamError == null) {
                delay(3500)
                showOverlay = false
            }
        }

        Dialog(
            onDismissRequest = onCloseVideoStream,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF05070C))
                    .pointerInput(url) {
                        detectTapGestures(
                            onTap = {
                                showOverlay = !showOverlay
                                overlayTouchTick++
                            }
                        )
                    }
            ) {
                if (streamError == null) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                videoViewRef = this
                                setOnPreparedListener { mp ->
                                    mediaPlayerRef = mp
                                    buffering = false
                                    durationMs = mp.duration.toLong().coerceAtLeast(0L)
                                    val vol = if (isMuted) 0f else 1f
                                    mp.setVolume(vol, vol)
                                    start()
                                    isPlaying = true
                                }
                                setOnInfoListener { _, what, _ ->
                                    when (what) {
                                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                                            buffering = true
                                            true
                                        }
                                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                                            buffering = false
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                setOnCompletionListener {
                                    isPlaying = false
                                    showOverlay = true
                                }
                                setOnErrorListener { _, what, extra ->
                                    buffering = false
                                    showOverlay = true
                                    streamError = "Codec/Format nicht direkt unterstützt ($what/$extra) — bitte \"Extern\" (z. B. VLC) nutzen."
                                    true
                                }
                                tag = url
                                setVideoURI(Uri.parse(url))
                            }
                        },
                        update = { view ->
                            videoViewRef = view
                            if (view.tag != url) {
                                view.tag = url
                                buffering = true
                                streamError = null
                                view.setVideoURI(Uri.parse(url))
                            }
                        },
                        modifier = Modifier.fillMaxSize().align(Alignment.Center)
                    )
                }

                if (buffering && streamError == null) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = SurfaceColors.Green, modifier = Modifier.size(42.dp))
                        Text("Puffere Video-Stream...", fontSize = 13.sp, color = SurfaceColors.Foreground)
                    }
                }

                streamError?.let { err ->
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(err, fontSize = 13.sp, color = SurfaceColors.Yellow)
                        ActionBtn("▶ In externem Player streamen", SurfaceColors.Green) {
                            onOpenVideoExternal(url, videoStreamMime)
                        }
                    }
                }

                // Custom Semi-Transparent Player Overlay
                AnimatedVisibility(
                    visible = showOverlay || streamError != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Top Gradient Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xDD05070C), Color(0x8805070C), Color.Transparent)
                                    )
                                )
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "🎬 ${entry.name}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SurfaceColors.Foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (folderVideos.size > 1 && videoIdx >= 0) {
                                    Text(
                                        text = "Video ${videoIdx + 1} / ${folderVideos.size} · Stream",
                                        fontSize = 11.sp,
                                        color = SurfaceColors.Muted
                                    )
                                }
                            }
                            ActionBtn("Extern", SurfaceColors.Accent) {
                                onOpenVideoExternal(url, videoStreamMime)
                            }
                            ActionBtn("✕", SurfaceColors.Red, onClick = onCloseVideoStream)
                        }

                        // Center Transport Controls
                        if (streamError == null) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (folderVideos.size > 1 && videoIdx >= 0) {
                                    OverlayCircleBtn("⏮", enabled = videoIdx > 0) {
                                        overlayTouchTick++
                                        if (videoIdx > 0) onStreamVideo(folderVideos[videoIdx - 1])
                                    }
                                }
                                OverlayCircleBtn("-10s", enabled = !buffering) {
                                    overlayTouchTick++
                                    videoViewRef?.let { vv ->
                                        val target = (vv.currentPosition - 10_000).coerceAtLeast(0)
                                        vv.seekTo(target)
                                        positionMs = target.toLong()
                                    }
                                }
                                OverlayCircleBtn(
                                    label = if (isPlaying) "⏸" else "▶",
                                    accent = SurfaceColors.Green,
                                    large = true,
                                    enabled = !buffering
                                ) {
                                    overlayTouchTick++
                                    videoViewRef?.let { vv ->
                                        if (vv.isPlaying) {
                                            vv.pause()
                                            isPlaying = false
                                        } else {
                                            vv.start()
                                            isPlaying = true
                                        }
                                    }
                                }
                                OverlayCircleBtn("+10s", enabled = !buffering) {
                                    overlayTouchTick++
                                    videoViewRef?.let { vv ->
                                        val maxPos = if (durationMs > 0L) durationMs.toInt() else vv.currentPosition + 10_000
                                        val target = (vv.currentPosition + 10_000).coerceAtMost(maxPos)
                                        vv.seekTo(target)
                                        positionMs = target.toLong()
                                    }
                                }
                                if (folderVideos.size > 1 && videoIdx >= 0) {
                                    OverlayCircleBtn("⏭", enabled = videoIdx < folderVideos.lastIndex) {
                                        overlayTouchTick++
                                        if (videoIdx < folderVideos.lastIndex) onStreamVideo(folderVideos[videoIdx + 1])
                                    }
                                }
                            }
                        }

                        // Bottom Seek & Controls Bar
                        if (streamError == null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color(0xAA05070C), Color(0xEE05070C))
                                        )
                                    )
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                val sliderMax = durationMs.coerceAtLeast(1L).toFloat()
                                val sliderVal = (if (isSeeking) seekDraftMs else positionMs.toFloat()).coerceIn(0f, sliderMax)
                                Slider(
                                    value = sliderVal,
                                    onValueChange = {
                                        isSeeking = true
                                        seekDraftMs = it
                                        overlayTouchTick++
                                    },
                                    onValueChangeFinished = {
                                        val target = seekDraftMs.toInt()
                                        videoViewRef?.seekTo(target)
                                        positionMs = target.toLong()
                                        isSeeking = false
                                        overlayTouchTick++
                                    },
                                    valueRange = 0f..sliderMax,
                                    colors = SliderDefaults.colors(
                                        thumbColor = SurfaceColors.Green,
                                        activeTrackColor = SurfaceColors.Green,
                                        inactiveTrackColor = SurfaceColors.Border
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${formatMediaTime(if (isSeeking) seekDraftMs.toLong() else positionMs)} / ${formatMediaTime(durationMs)}",
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = SurfaceColors.Foreground
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ActionBtn(
                                            text = if (isMuted) "🔇 Ton aus" else "🔊 Ton",
                                            color = if (isMuted) SurfaceColors.Red else SurfaceColors.Muted
                                        ) {
                                            overlayTouchTick++
                                            isMuted = !isMuted
                                            val v = if (isMuted) 0f else 1f
                                            try {
                                                mediaPlayerRef?.setVolume(v, v)
                                            } catch (_: Throwable) {
                                            }
                                        }
                                        ActionBtn(
                                            text = "${playbackSpeed}x",
                                            color = if (playbackSpeed != 1.0f) SurfaceColors.Accent else SurfaceColors.Muted
                                        ) {
                                            overlayTouchTick++
                                            val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                            val next = speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size]
                                            playbackSpeed = next
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                                try {
                                                    mediaPlayerRef?.let { mp ->
                                                        mp.playbackParams = mp.playbackParams.setSpeed(next)
                                                    }
                                                } catch (_: Throwable) {
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Audio / Sound Stream Player Overlay (SFTP HTTP Range Streaming via MediaPlayer)
    if (audioStreamEntry != null && audioStreamUrl != null) {
        val entry = audioStreamEntry
        val url = audioStreamUrl
        val folderAudios = remember(visibleItems) {
            visibleItems.filter { !it.isDir && isAudioFileName(it.name) }
        }
        val audioIdx = folderAudios.indexOfFirst { it.path == entry.path }

        var buffering by remember(url) { mutableStateOf(true) }
        var audioError by remember(url) { mutableStateOf<String?>(null) }
        var isPlaying by remember(url) { mutableStateOf(false) }
        var positionMs by remember(url) { mutableLongStateOf(0L) }
        var durationMs by remember(url) { mutableLongStateOf(0L) }
        var isSeeking by remember(url) { mutableStateOf(false) }
        var seekDraftMs by remember(url) { mutableFloatStateOf(0f) }
        var isMuted by remember(url) { mutableStateOf(false) }
        var repeatOne by remember { mutableStateOf(false) }
        var playerRef by remember(url) { mutableStateOf<MediaPlayer?>(null) }

        DisposableEffect(url) {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setOnPreparedListener { ready ->
                    buffering = false
                    durationMs = ready.duration.toLong().coerceAtLeast(0L)
                    ready.isLooping = repeatOne
                    val vol = if (isMuted) 0f else 1f
                    ready.setVolume(vol, vol)
                    ready.start()
                    isPlaying = true
                }
                setOnCompletionListener {
                    isPlaying = false
                    if (!repeatOne && audioIdx >= 0 && audioIdx < folderAudios.lastIndex) {
                        onStreamAudio(folderAudios[audioIdx + 1])
                    }
                }
                setOnErrorListener { _, what, extra ->
                    buffering = false
                    isPlaying = false
                    audioError = "Audio-Format nicht direkt unterstützt ($what/$extra) — bitte \"Extern\" nutzen."
                    true
                }
            }
            playerRef = mp
            try {
                mp.setDataSource(url)
                mp.prepareAsync()
            } catch (e: Exception) {
                buffering = false
                audioError = "Audio-Stream fehlgeschlagen: ${e.message}"
            }
            onDispose {
                playerRef = null
                try {
                    if (mp.isPlaying) mp.stop()
                } catch (_: Throwable) {
                }
                try {
                    mp.release()
                } catch (_: Throwable) {
                }
            }
        }

        LaunchedEffect(url, playerRef) {
            while (true) {
                val mp = playerRef
                if (mp != null && !isSeeking && !buffering && audioError == null) {
                    try {
                        val d = mp.duration.toLong()
                        if (d > 0L) durationMs = d
                        val p = mp.currentPosition.toLong()
                        if (p >= 0L) positionMs = p
                        isPlaying = mp.isPlaying
                    } catch (_: Throwable) {
                    }
                }
                delay(300)
            }
        }

        Dialog(
            onDismissRequest = onCloseAudioStream,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC060910))
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = SurfaceColors.Card,
                    border = BorderStroke(1.5.dp, SurfaceColors.Green.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (folderAudios.size > 1 && audioIdx >= 0) {
                                    "AUDIO-STREAM (${audioIdx + 1}/${folderAudios.size})"
                                } else {
                                    "AUDIO-STREAM"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = SurfaceColors.Green
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ActionBtn("Extern", SurfaceColors.Accent) {
                                    onOpenVideoExternal(url, audioStreamMime)
                                    onCloseAudioStream()
                                }
                                ActionBtn("✕", SurfaceColors.Red, onClick = onCloseAudioStream)
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = SurfaceColors.Green.copy(alpha = 0.14f),
                            border = BorderStroke(1.5.dp, SurfaceColors.Green.copy(alpha = 0.55f)),
                            modifier = Modifier.size(74.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (buffering && audioError == null) {
                                    CircularProgressIndicator(color = SurfaceColors.Green, modifier = Modifier.size(34.dp))
                                } else {
                                    Text(text = if (isPlaying) "🎵" else "🎧", fontSize = 30.sp)
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = entry.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = SurfaceColors.Foreground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    audioError != null -> audioError!!
                                    buffering -> "Puffere Audio-Stream..."
                                    isPlaying -> "Wiedergabe läuft · ${entry.sizeText.ifBlank { "Stream" }}"
                                    else -> "Pausiert · ${entry.sizeText.ifBlank { "Stream" }}"
                                },
                                fontSize = 12.sp,
                                color = if (audioError != null) SurfaceColors.Yellow else SurfaceColors.Muted
                            )
                        }

                        if (audioError == null) {
                            val sliderMax = durationMs.coerceAtLeast(1L).toFloat()
                            val sliderVal = (if (isSeeking) seekDraftMs else positionMs.toFloat()).coerceIn(0f, sliderMax)
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Slider(
                                    value = sliderVal,
                                    onValueChange = {
                                        isSeeking = true
                                        seekDraftMs = it
                                    },
                                    onValueChangeFinished = {
                                        val target = seekDraftMs.toInt()
                                        try {
                                            playerRef?.seekTo(target)
                                        } catch (_: Throwable) {
                                        }
                                        positionMs = target.toLong()
                                        isSeeking = false
                                    },
                                    valueRange = 0f..sliderMax,
                                    colors = SliderDefaults.colors(
                                        thumbColor = SurfaceColors.Green,
                                        activeTrackColor = SurfaceColors.Green,
                                        inactiveTrackColor = SurfaceColors.Border
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = formatMediaTime(if (isSeeking) seekDraftMs.toLong() else positionMs),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = SurfaceColors.Muted
                                    )
                                    Text(
                                        text = formatMediaTime(durationMs),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = SurfaceColors.Muted
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (folderAudios.size > 1 && audioIdx >= 0) {
                                    OverlayCircleBtn("⏮", enabled = audioIdx > 0) {
                                        if (audioIdx > 0) onStreamAudio(folderAudios[audioIdx - 1])
                                    }
                                }
                                OverlayCircleBtn("-10s", enabled = !buffering) {
                                    playerRef?.let { mp ->
                                        val target = (mp.currentPosition - 10_000).coerceAtLeast(0)
                                        mp.seekTo(target)
                                        positionMs = target.toLong()
                                    }
                                }
                                OverlayCircleBtn(
                                    label = if (isPlaying) "⏸" else "▶",
                                    accent = SurfaceColors.Green,
                                    large = true,
                                    enabled = !buffering
                                ) {
                                    playerRef?.let { mp ->
                                        if (mp.isPlaying) {
                                            mp.pause()
                                            isPlaying = false
                                        } else {
                                            mp.start()
                                            isPlaying = true
                                        }
                                    }
                                }
                                OverlayCircleBtn("+10s", enabled = !buffering) {
                                    playerRef?.let { mp ->
                                        val maxPos = if (durationMs > 0L) durationMs.toInt() else mp.currentPosition + 10_000
                                        val target = (mp.currentPosition + 10_000).coerceAtMost(maxPos)
                                        mp.seekTo(target)
                                        positionMs = target.toLong()
                                    }
                                }
                                if (folderAudios.size > 1 && audioIdx >= 0) {
                                    OverlayCircleBtn("⏭", enabled = audioIdx < folderAudios.lastIndex) {
                                        if (audioIdx < folderAudios.lastIndex) onStreamAudio(folderAudios[audioIdx + 1])
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ActionBtn(
                                    text = if (repeatOne) "🔁 Endlos: AN" else "🔁 Endlos: AUS",
                                    color = if (repeatOne) SurfaceColors.Accent else SurfaceColors.Muted,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    repeatOne = !repeatOne
                                    try {
                                        playerRef?.isLooping = repeatOne
                                    } catch (_: Throwable) {
                                    }
                                }
                                ActionBtn(
                                    text = if (isMuted) "🔇 Ton aus" else "🔊 Ton an",
                                    color = if (isMuted) SurfaceColors.Red else SurfaceColors.Muted,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    isMuted = !isMuted
                                    val v = if (isMuted) 0f else 1f
                                    try {
                                        playerRef?.setVolume(v, v)
                                    } catch (_: Throwable) {
                                    }
                                }
                            }
                        } else {
                            ActionBtn("▶ In externem Player streamen", SurfaceColors.Green, Modifier.fillMaxWidth()) {
                                onOpenVideoExternal(url, audioStreamMime)
                                onCloseAudioStream()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayCircleBtn(
    label: String,
    accent: Color = SurfaceColors.Foreground,
    large: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (large) accent.copy(alpha = 0.25f) else Color(0xAA161E2E),
        border = BorderStroke(if (large) 2.dp else 1.dp, if (enabled) accent.copy(alpha = 0.85f) else SurfaceColors.Border),
        modifier = Modifier
            .size(if (large) 62.dp else 48.dp)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = if (large) 22.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) SurfaceColors.Foreground else SurfaceColors.Muted,
                maxLines = 1
            )
        }
    }
}

private fun formatMediaTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
    }
}

private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    } catch (_: Throwable) {
        null
    }
}

private fun isImageFileName(name: String): Boolean {
    val low = name.lowercase()
    return low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") ||
        low.endsWith(".webp") || low.endsWith(".gif") || low.endsWith(".bmp") ||
        low.endsWith(".heic") || low.endsWith(".heif")
}

private fun isVideoFileName(name: String): Boolean {
    val low = name.lowercase()
    return low.endsWith(".mp4") || low.endsWith(".mkv") || low.endsWith(".webm") ||
        low.endsWith(".mov") || low.endsWith(".avi") || low.endsWith(".m4v") ||
        low.endsWith(".3gp") || low.endsWith(".ts") || low.endsWith(".m2ts") ||
        low.endsWith(".flv") || low.endsWith(".wmv")
}

private fun isAudioFileName(name: String): Boolean {
    val low = name.lowercase()
    return low.endsWith(".mp3") || low.endsWith(".flac") || low.endsWith(".ogg") ||
        low.endsWith(".oga") || low.endsWith(".opus") || low.endsWith(".wav") ||
        low.endsWith(".m4a") || low.endsWith(".aac") || low.endsWith(".wma") ||
        low.endsWith(".mka")
}

private fun isArchiveFileName(name: String): Boolean {
    val low = name.lowercase()
    return low.endsWith(".zip") || low.endsWith(".tar.gz") || low.endsWith(".tgz") ||
        low.endsWith(".tar.xz") || low.endsWith(".tar.bz2") || low.endsWith(".tar") ||
        low.endsWith(".7z") || low.endsWith(".rar")
}
