package de.mikebrot.surface4touch.net

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import de.mikebrot.surface4touch.model.RemoteFileEntry
import de.mikebrot.surface4touch.model.RemoteFilesResult
import de.mikebrot.surface4touch.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object LocalFileManager {

    fun hasAllFilesPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun openAllFilesPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Throwable) {
            }
            try {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Throwable) {
            }
        }
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    fun listLocalVolumes(context: Context): List<StorageVolumeInfo> {
        val result = mutableListOf<StorageVolumeInfo>()
        val seenPaths = linkedSetOf<String>()

        val internalRoot = Environment.getExternalStorageDirectory()
        val internalPath = internalRoot.absolutePath.trimEnd('/').ifBlank { "/storage/emulated/0" }
        seenPaths.add(internalPath)
        result.add(
            StorageVolumeInfo(
                id = "phone_internal",
                label = "Handy",
                rootPath = internalPath,
                isRemote = false
            )
        )

        var sdIndex = 1
        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            for (vol in sm.storageVolumes) {
                if (vol.isPrimary) continue
                val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    vol.directory
                } else {
                    val uuid = vol.uuid
                    if (!uuid.isNullOrBlank()) File("/storage/$uuid") else null
                }
                val path = dir?.absolutePath?.trimEnd('/') ?: continue
                if (path in seenPaths || !dir.exists() || !dir.isDirectory) continue
                seenPaths.add(path)
                val rawDesc = try {
                    vol.getDescription(context)?.trim().orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                val lbl = when {
                    rawDesc.contains("usb", ignoreCase = true) -> "Handy-USB"
                    sdIndex == 1 -> "SD-Karte"
                    else -> "SD-Karte $sdIndex"
                }
                sdIndex++
                result.add(
                    StorageVolumeInfo(
                        id = "local_${vol.uuid ?: path.hashCode()}",
                        label = lbl,
                        rootPath = path,
                        isRemote = false
                    )
                )
            }
        } catch (_: Throwable) {
        }

        // Fallback scan via getExternalFilesDirs for older Android / OEM builds
        try {
            val dirs = context.getExternalFilesDirs(null)
            for (d in dirs) {
                if (d == null) continue
                val p = d.absolutePath
                val marker = "/Android/data"
                val idx = p.indexOf(marker)
                if (idx <= 0) continue
                val root = p.substring(0, idx).trimEnd('/')
                if (root in seenPaths) continue
                val f = File(root)
                if (f.exists() && f.isDirectory) {
                    seenPaths.add(root)
                    val lbl = if (sdIndex == 1) "SD-Karte" else "SD-Karte $sdIndex"
                    sdIndex++
                    result.add(
                        StorageVolumeInfo(
                            id = "local_${root.hashCode()}",
                            label = lbl,
                            rootPath = root,
                            isRemote = false
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }

        return result
    }

    suspend fun listLocalFiles(dirPath: String, volumeRoot: String): RemoteFilesResult = withContext(Dispatchers.IO) {
        try {
            val cleanRoot = volumeRoot.trimEnd('/').ifBlank { "/" }
            val raw = dirPath.trim().ifBlank { cleanRoot }
            val targetPath = if (raw == "/") "/" else raw.trimEnd('/').ifBlank { "/" }
            val dir = File(targetPath)
            if (!dir.exists() || !dir.isDirectory) {
                return@withContext RemoteFilesResult(
                    ok = false,
                    dir = targetPath,
                    parent = cleanRoot,
                    error = "Ordner nicht gefunden oder nicht lesbar: $targetPath"
                )
            }
            val listed = dir.listFiles()
            if (listed == null) {
                return@withContext RemoteFilesResult(
                    ok = false,
                    dir = targetPath,
                    parent = computeParent(targetPath, cleanRoot),
                    error = "Kein Zugriff auf $targetPath — bitte Dateizugriff erlauben"
                )
            }

            val dateFmt = SimpleDateFormat("dd.MM.yy HH:mm", Locale.GERMANY)
            val items = listed.map { f ->
                val isDir = f.isDirectory
                val sizeBytes = if (isDir) 0L else f.length()
                val modMs = f.lastModified()
                val perms = buildString {
                    append(if (isDir) 'd' else '-')
                    append(if (f.canRead()) 'r' else '-')
                    append(if (f.canWrite()) 'w' else '-')
                }
                RemoteFileEntry(
                    name = f.name,
                    path = f.absolutePath,
                    isDir = isDir,
                    sizeBytes = sizeBytes,
                    sizeText = if (isDir) "" else formatBytes(sizeBytes),
                    modifiedEpoch = modMs / 1000L,
                    modifiedText = if (modMs > 0L) dateFmt.format(Date(modMs)) else "",
                    permissions = perms
                )
            }.sortedWith(compareByDescending<RemoteFileEntry> { it.isDir }.thenBy { it.name.lowercase() })

            var totalGb = 0
            var usedGb = 0
            var pct = 0
            var freeText = ""
            try {
                val stat = StatFs(targetPath)
                val totalB = stat.totalBytes
                val availB = stat.availableBytes
                val usedB = (totalB - availB).coerceAtLeast(0L)
                totalGb = (totalB / (1024.0 * 1024.0 * 1024.0)).toInt()
                usedGb = (usedB / (1024.0 * 1024.0 * 1024.0)).toInt()
                pct = if (totalB > 0L) ((usedB * 100L) / totalB).toInt().coerceIn(0, 100) else 0
                freeText = "${formatBytes(availB)} frei"
            } catch (_: Throwable) {
            }

            RemoteFilesResult(
                ok = true,
                dir = targetPath,
                parent = computeParent(targetPath, cleanRoot),
                diskUsedGb = usedGb,
                diskTotalGb = totalGb,
                diskPct = pct,
                diskFreeText = freeText,
                mediaDir = cleanRoot,
                items = items
            )
        } catch (e: Exception) {
            RemoteFilesResult(
                ok = false,
                dir = dirPath,
                parent = volumeRoot,
                error = e.message ?: "Lokaler Dateifehler"
            )
        }
    }

    private fun computeParent(current: String, volumeRoot: String): String {
        val cleanCur = current.trimEnd('/').ifBlank { "/" }
        val cleanRoot = volumeRoot.trimEnd('/').ifBlank { "/" }
        if (cleanCur == cleanRoot || cleanCur == "/") return cleanRoot
        val p = cleanCur.substringBeforeLast('/', "").ifBlank { "/" }
        return if (p.length < cleanRoot.length && cleanCur.startsWith(cleanRoot)) cleanRoot else p
    }

    suspend fun copyOrMoveLocal(
        sources: List<String>,
        targetDirPath: String,
        isMove: Boolean,
        onProgress: (Float, String) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = File(targetDirPath)
            if (!destDir.exists() || !destDir.isDirectory) {
                error("Zielordner existiert nicht: $targetDirPath")
            }

            val srcFiles = sources.map { File(it) }
            val totalBytes = srcFiles.sumOf { computeTreeBytes(it) }.coerceAtLeast(1L)
            var doneBytes = 0L
            var count = 0

            for (src in srcFiles) {
                if (!src.exists()) error("Quelle nicht gefunden: ${src.name}")
                val srcCanon = src.canonicalPath
                val destDirCanon = destDir.canonicalPath
                if (src.isDirectory && (destDirCanon == srcCanon || destDirCanon.startsWith("$srcCanon/"))) {
                    error("Ordner kann nicht in sich selbst kopiert werden: ${src.name}")
                }
                var dst = File(destDir, src.name)
                if (src.canonicalPath == dst.canonicalPath) continue

                if (isMove) {
                    if (dst.exists()) error("Ziel existiert bereits: ${src.name}")
                    onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), src.name)
                    if (src.renameTo(dst)) {
                        doneBytes += computeTreeBytes(dst)
                        onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), src.name)
                        count++
                        continue
                    }
                    // Cross-volume move (e.g. Internal <-> SD card): copy then delete
                    copyTree(src, dst) { added, label ->
                        doneBytes += added
                        onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), label)
                    }
                    src.deleteRecursively()
                    count++
                } else {
                    if (dst.exists()) {
                        dst = uniqueCopyTarget(destDir, src.name, src.isDirectory)
                    }
                    copyTree(src, dst) { added, label ->
                        doneBytes += added
                        onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), label)
                    }
                    count++
                }
            }
            onProgress(1f, "Fertig")
            count
        }
    }

    private fun computeTreeBytes(f: File): Long {
        if (!f.exists()) return 0L
        if (f.isFile) return f.length().coerceAtLeast(1L)
        var sum = 0L
        f.walkTopDown().forEach { child ->
            if (child.isFile) sum += child.length().coerceAtLeast(1L)
        }
        return sum.coerceAtLeast(1L)
    }

    private fun copyTree(src: File, dst: File, onChunk: (Long, String) -> Unit) {
        if (src.isDirectory) {
            if (!dst.exists() && !dst.mkdirs()) error("Ordner konnte nicht erstellt werden: ${dst.name}")
            src.listFiles()?.forEach { child ->
                copyTree(child, File(dst, child.name), onChunk)
            }
        } else {
            val buf = ByteArray(64 * 1024)
            FileInputStream(src).use { ins ->
                FileOutputStream(dst).use { outs ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        outs.write(buf, 0, n)
                        onChunk(n.toLong(), src.name)
                    }
                }
            }
        }
    }

    fun uniqueCopyTarget(destDir: File, originalName: String, isDir: Boolean): File {
        var n = 1
        val dot = if (isDir || originalName.startsWith(".")) -1 else originalName.lastIndexOf('.')
        while (true) {
            val suffix = if (n == 1) "_kopie" else "_kopie_$n"
            val candName = if (dot > 0) {
                originalName.substring(0, dot) + suffix + originalName.substring(dot)
            } else {
                originalName + suffix
            }
            val cand = File(destDir, candName)
            if (!cand.exists()) return cand
            n++
        }
    }

    suspend fun renameLocal(oldPath: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = newName.trim()
            if (clean.isEmpty() || clean.contains("/") || clean == "." || clean == "..") {
                error("Ungültiger Name")
            }
            val src = File(oldPath)
            val parent = src.parentFile ?: error("Übergeordneter Ordner fehlt")
            val dst = File(parent, clean)
            if (dst.exists()) error("Ziel existiert bereits")
            if (!src.renameTo(dst)) error("Umbenennen fehlgeschlagen")
            Unit
        }
    }

    suspend fun deleteLocal(paths: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            for (p in paths) {
                val f = File(p)
                if (f.exists() && !f.deleteRecursively()) {
                    error("Konnte nicht gelöscht werden: ${f.name}")
                }
            }
            Unit
        }
    }

    suspend fun createLocalDir(parentDir: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim()
            if (clean.isEmpty() || clean.contains("/") || clean == "." || clean == "..") error("Ungültiger Ordnername")
            val f = File(parentDir, clean)
            if (!f.mkdirs() && !f.isDirectory) error("Ordner konnte nicht erstellt werden")
            Unit
        }
    }

    suspend fun createLocalFile(parentDir: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim()
            if (clean.isEmpty() || clean.contains("/") || clean == "." || clean == "..") error("Ungültiger Dateiname")
            val f = File(parentDir, clean)
            if (f.exists()) error("Datei existiert bereits")
            if (!f.createNewFile()) error("Datei konnte nicht erstellt werden")
            Unit
        }
    }

    suspend fun readLocalText(path: String, maxBytes: Int = 131072): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(path)
            FileInputStream(f).use { ins ->
                val buf = ByteArray(maxBytes)
                val n = ins.read(buf)
                if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
            }
        }
    }

    suspend fun writeLocalText(path: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            File(path).writeText(content, Charsets.UTF_8)
        }
    }

    suspend fun readLocalBytes(path: String, maxBytes: Long = 25L * 1024 * 1024): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(path)
            if (f.length() > maxBytes) error("Bild zu groß für Vorschau (> 25 MB)")
            f.readBytes()
        }
    }

    suspend fun compressLocal(sources: List<String>, targetDir: String, zipName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanZip = zipName.trim().let { if (it.endsWith(".zip", true)) it else "$it.zip" }
            var dest = File(targetDir, cleanZip)
            if (dest.exists()) dest = uniqueCopyTarget(File(targetDir), cleanZip, false)
            ZipOutputStream(BufferedOutputStream(FileOutputStream(dest))).use { zos ->
                val buf = ByteArray(32 * 1024)
                for (srcPath in sources) {
                    val src = File(srcPath)
                    if (src.isDirectory) {
                        val base = src.parentFile ?: src
                        src.walkTopDown().forEach { child ->
                            val rel = child.relativeTo(base).path
                            if (child.isDirectory) {
                                if (child.listFiles().isNullOrEmpty()) {
                                    zos.putNextEntry(ZipEntry("$rel/"))
                                    zos.closeEntry()
                                }
                            } else {
                                zos.putNextEntry(ZipEntry(rel))
                                BufferedInputStream(FileInputStream(child)).use { bis ->
                                    while (true) {
                                        val n = bis.read(buf)
                                        if (n <= 0) break
                                        zos.write(buf, 0, n)
                                    }
                                }
                                zos.closeEntry()
                            }
                        }
                    } else if (src.isFile) {
                        zos.putNextEntry(ZipEntry(src.name))
                        BufferedInputStream(FileInputStream(src)).use { bis ->
                            while (true) {
                                val n = bis.read(buf)
                                if (n <= 0) break
                                zos.write(buf, 0, n)
                            }
                        }
                        zos.closeEntry()
                    }
                }
            }
            dest.name
        }
    }

    suspend fun extractLocalZip(archivePath: String, targetDir: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!archivePath.lowercase().endsWith(".zip")) {
                error("Auf dem Handy wird aktuell nur .zip entpackt")
            }
            val destRoot = File(targetDir).canonicalFile
            val destPrefix = destRoot.path + File.separator
            val buf = ByteArray(32 * 1024)
            ZipInputStream(BufferedInputStream(FileInputStream(archivePath))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val outFile = File(destRoot, entry.name).canonicalFile
                    if (!outFile.path.startsWith(destPrefix)) {
                        error("Unsicherer Archivpfad: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
            Unit
        }
    }

    fun openLocalFile(context: Context, path: String): Result<Unit> {
        return runCatching {
            val file = File(path)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val ext = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }
}
