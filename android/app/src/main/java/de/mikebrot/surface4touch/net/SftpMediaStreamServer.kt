package de.mikebrot.surface4touch.net

import com.jcraft.jsch.ChannelSftp
import de.mikebrot.surface4touch.model.ConnectionConfig
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight loopback HTTP/1.1 range-streaming server (127.0.0.1) backed by SFTP
 * (or local File) so remote Surface movies and images stream instantly with seek support
 * without downloading the file to phone storage first.
 */
class SftpMediaStreamServer(private val ssh: SshManager) {

    data class StreamTarget(
        val token: String,
        val path: String,
        val fileName: String,
        val mimeType: String,
        val isRemote: Boolean,
        val config: ConnectionConfig,
        @Volatile var cachedSize: Long = -1L
    )

    private val running = AtomicBoolean(false)
    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workers: ExecutorService? = null
    private val targets = ConcurrentHashMap<String, StreamTarget>()

    fun registerStream(
        path: String,
        fileName: String,
        isRemote: Boolean,
        config: ConnectionConfig,
        knownSize: Long = -1L
    ): Pair<String, String> {
        ensureStarted()
        // Keep only the most recent few streams registered to stay tidy.
        if (targets.size > 16) {
            targets.keys.take(targets.size - 8).forEach { targets.remove(it) }
        }
        val token = UUID.randomUUID().toString().replace("-", "").take(16)
        val mime = guessMimeType(fileName)
        targets[token] = StreamTarget(
            token = token,
            path = path,
            fileName = fileName,
            mimeType = mime,
            isRemote = isRemote,
            config = config,
            cachedSize = if (knownSize > 0L) knownSize else -1L
        )
        val port = serverSocket?.localPort ?: error("Stream-Server konnte nicht gestartet werden")
        val safeName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:$port/media/$token/$safeName" to mime
    }

    private fun ensureStarted() {
        synchronized(lock) {
            if (running.get() && serverSocket != null && !serverSocket!!.isClosed) return
            val sock = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = sock
            workers = Executors.newCachedThreadPool()
            running.set(true)
            acceptThread = Thread({
                while (running.get() && !sock.isClosed) {
                    try {
                        val client = sock.accept()
                        workers?.execute { handleClient(client) }
                    } catch (_: Exception) {
                        if (!running.get()) break
                    }
                }
            }, "SftpMediaStreamAccept").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            running.set(false)
            targets.clear()
            try {
                serverSocket?.close()
            } catch (_: Exception) {
            }
            serverSocket = null
            workers?.shutdownNow()
            workers = null
            acceptThread = null
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 15000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.ISO_8859_1))
            val out = sock.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeStatus(out, 400, "Bad Request")
                return
            }
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore("?")

            var rangeHeader: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim()
                    if (key.equals("Range", ignoreCase = true)) {
                        rangeHeader = line.substring(colon + 1).trim()
                    }
                }
            }

            if (method != "GET" && method != "HEAD") {
                writeStatus(out, 405, "Method Not Allowed")
                return
            }

            val segments = rawPath.split("/").filter { it.isNotEmpty() }
            if (segments.size < 2 || segments[0] != "media") {
                writeStatus(out, 404, "Not Found")
                return
            }
            val target = targets[segments[1]]
            if (target == null) {
                writeStatus(out, 404, "Not Found")
                return
            }

            if (target.isRemote) {
                serveRemote(target, method, rangeHeader, out)
            } else {
                serveLocal(target, method, rangeHeader, out)
            }
        }
    }

    private fun serveRemote(
        target: StreamTarget,
        method: String,
        rangeHeader: String?,
        out: OutputStream
    ) {
        var sftp: ChannelSftp? = null
        try {
            sftp = ssh.openSftpChannel(target.config)
            val totalSize = if (target.cachedSize > 0L) {
                target.cachedSize
            } else {
                val sz = sftp.stat(target.path).size
                target.cachedSize = sz
                sz
            }
            if (totalSize <= 0L) {
                writeStatus(out, 404, "Not Found")
                return
            }

            val (start, end, isPartial) = parseRange(rangeHeader, totalSize) ?: run {
                writeRangeNotSatisfiable(out, totalSize)
                return
            }
            val contentLength = (end - start) + 1L
            writeMediaHeaders(out, target.mimeType, totalSize, start, end, contentLength, isPartial)
            if (method == "HEAD") return

            val rawIn = sftp.get(target.path, null, start)
            BufferedInputStream(rawIn, 65536).use { input ->
                val buf = ByteArray(65536)
                var remaining = contentLength
                while (remaining > 0L && running.get()) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val n = input.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
                out.flush()
            }
        } catch (_: Exception) {
            // Client closed connection / seeked away, or SFTP interrupted.
        } finally {
            try {
                sftp?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun serveLocal(
        target: StreamTarget,
        method: String,
        rangeHeader: String?,
        out: OutputStream
    ) {
        try {
            val file = File(target.path)
            if (!file.isFile) {
                writeStatus(out, 404, "Not Found")
                return
            }
            val totalSize = file.length()
            if (totalSize <= 0L) {
                writeStatus(out, 404, "Not Found")
                return
            }
            val (start, end, isPartial) = parseRange(rangeHeader, totalSize) ?: run {
                writeRangeNotSatisfiable(out, totalSize)
                return
            }
            val contentLength = (end - start) + 1L
            writeMediaHeaders(out, target.mimeType, totalSize, start, end, contentLength, isPartial)
            if (method == "HEAD") return

            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(65536)
                var remaining = contentLength
                while (remaining > 0L && running.get()) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val n = raf.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
                out.flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun parseRange(rangeHeader: String?, totalSize: Long): Triple<Long, Long, Boolean>? {
        if (rangeHeader.isNullOrBlank() || !rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            return Triple(0L, totalSize - 1L, false)
        }
        val spec = rangeHeader.substringAfter("=").substringBefore(",").trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()
        val start: Long
        val end: Long
        if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            start = maxOf(0L, totalSize - suffix)
            end = totalSize - 1L
        } else {
            start = startStr.toLongOrNull() ?: return null
            end = if (endStr.isEmpty()) totalSize - 1L else (endStr.toLongOrNull() ?: return null)
        }
        if (start < 0L || start >= totalSize || end < start) return null
        val clampedEnd = minOf(end, totalSize - 1L)
        return Triple(start, clampedEnd, true)
    }

    private fun writeMediaHeaders(
        out: OutputStream,
        mimeType: String,
        totalSize: Long,
        start: Long,
        end: Long,
        contentLength: Long,
        isPartial: Boolean
    ) {
        val sb = StringBuilder()
        if (isPartial) {
            sb.append("HTTP/1.1 206 Partial Content\r\n")
            sb.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(totalSize).append("\r\n")
        } else {
            sb.append("HTTP/1.1 200 OK\r\n")
        }
        sb.append("Content-Type: ").append(mimeType).append("\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Content-Length: ").append(contentLength).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun writeRangeNotSatisfiable(out: OutputStream, totalSize: Long) {
        val hdr = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalSize\r\nConnection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun writeStatus(out: OutputStream, code: Int, reason: String) {
        val hdr = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    companion object {
        fun guessMimeType(name: String): String {
            return when (name.substringAfterLast('.', "").lowercase()) {
                "mp4", "m4v" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                "avi" -> "video/x-msvideo"
                "3gp" -> "video/3gpp"
                "ts", "m2ts" -> "video/mp2t"
                "flv" -> "video/x-flv"
                "wmv" -> "video/x-ms-wmv"
                "mp3" -> "audio/mpeg"
                "flac" -> "audio/flac"
                "ogg", "oga" -> "audio/ogg"
                "opus" -> "audio/opus"
                "wav" -> "audio/wav"
                "m4a" -> "audio/mp4"
                "aac" -> "audio/aac"
                "wma" -> "audio/x-ms-wma"
                "mka" -> "audio/x-matroska"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "bmp" -> "image/bmp"
                "heic", "heif" -> "image/heic"
                else -> "application/octet-stream"
            }
        }
    }
}
