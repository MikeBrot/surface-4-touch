package de.mikebrot.surface4touch.net

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import de.mikebrot.surface4touch.model.ConnectionConfig
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Localhost-only HTTP bridge (127.0.0.1:8797) running inside SurfaceBackgroundService.
 * Lets Omalauncher / local Linux voice agents control the Surface Pro 4 or connected PC
 * directly (status, screenshots, windows, mouse/touch/keyboard, Omarchy menu, exec, files)
 * while Surface 4 Touch runs in the background.
 */
class LocalAgentBridge(private val context: Context) {

    companion object {
        const val PORT = 8797
        private const val PREFS_NAME = "surface4touch"
        private const val PREF_TOKEN = "agentBridgeToken"
    }

    private val ssh = SshManager()
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var running = false
    @Volatile
    private var tokenPublished = false
    @Volatile
    private var bridgeToken = ""
    private var acceptThread: Thread? = null
    private var pool: ExecutorService? = null

    fun isRunning(): Boolean = running

    fun start() {
        if (running) {
            publishDescriptor()
            return
        }
        bridgeToken = ensureToken()
        tokenPublished = publishDescriptor()

        val ss = try {
            ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1"))
        } catch (_: Throwable) {
            return
        }
        serverSocket = ss
        running = true
        pool = Executors.newCachedThreadPool { r ->
            Thread(r, "agent-bridge-worker").apply { isDaemon = true }
        }
        acceptThread = Thread({
            while (running && !ss.isClosed) {
                try {
                    val sock = ss.accept()
                    pool?.execute { handleClient(sock) }
                } catch (_: Throwable) {
                    if (!running) break
                }
            }
        }, "agent-bridge-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        try {
            pool?.shutdownNow()
        } catch (_: Throwable) {
        }
        pool = null
        acceptThread = null
        ssh.disconnect()
    }

    private fun ensureToken(): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(PREF_TOKEN, null)
        if (!existing.isNullOrBlank() && existing.length >= 24) return existing
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(PREF_TOKEN, hex).apply()
        return hex
    }

    private fun readConfig(): ConnectionConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return ConnectionConfig(
            host = prefs.getString("host", "192.168.178.99") ?: "192.168.178.99",
            wifiHost = prefs.getString("wifiHost", "192.168.178.99") ?: "192.168.178.99",
            sshPort = prefs.getInt("sshPort", 22),
            monitorPort = prefs.getInt("monitorPort", 8799),
            user = prefs.getString("user", "oparchy") ?: "oparchy",
            password = prefs.getString("password", "") ?: "",
            privateKeyPem = prefs.getString("privateKeyPem", "") ?: "",
            sudoPassword = prefs.getString("sudoPassword", "") ?: "",
            useKeyAuth = prefs.getBoolean("useKeyAuth", false),
            connMode = prefs.getString("connMode", "WLAN") ?: "WLAN",
            autoCableConnect = prefs.getBoolean("autoCableConnect", true)
        )
    }

    private fun saveConfig(c: ConnectionConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("host", c.host)
            .putString("wifiHost", c.wifiHost)
            .putInt("sshPort", c.sshPort)
            .putInt("monitorPort", c.monitorPort)
            .putString("user", c.user)
            .putString("password", c.password)
            .putString("privateKeyPem", c.privateKeyPem)
            .putString("sudoPassword", c.sudoPassword)
            .putBoolean("useKeyAuth", c.useKeyAuth)
            .putString("connMode", c.connMode)
            .putBoolean("autoCableConnect", c.autoCableConnect)
            .apply()
    }

    private fun appVersion(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }

    fun publishDescriptor(): Boolean {
        val cfg = readConfig()
        val json = JSONObject()
            .put("url", "http://127.0.0.1:$PORT")
            .put("port", PORT)
            .put("token", bridgeToken)
            .put("host", cfg.host)
            .put("user", cfg.user)
            .put("connMode", cfg.connMode)
            .put("version", appVersion())
            .toString(2)

        try {
            File(context.filesDir, "bridge.json").writeText(json)
        } catch (_: Throwable) {
        }

        // Direct write to /sdcard/Download/Surface4Touch/bridge.json (readable by Omalauncher Linux)
        try {
            val dlDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Surface4Touch"
            )
            if (dlDir.exists() || dlDir.mkdirs()) {
                File(dlDir, "bridge.json").writeText(json)
                return true
            }
        } catch (_: Throwable) {
        }

        // Fallback via MediaStore.Downloads (works on Android 10-15 without MANAGE_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/Surface4Touch/"
                val sel = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
                resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, sel, arrayOf("bridge.json", relPath))
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "bridge.json")
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun handleClient(sock: Socket) {
        try {
            sock.soTimeout = 15000
            val ins = BufferedInputStream(sock.getInputStream())
            val out = sock.getOutputStream()

            val requestLine = readLineAscii(ins) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val path = rawTarget.substringBefore("?")
            val queryStr = rawTarget.substringAfter("?", "")
            val query = parseQuery(queryStr)

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineAscii(ins) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            val contentLen = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
            val bodyBytes = if (contentLen > 0) readExact(ins, contentLen) else ByteArray(0)
            val bodyText = if (bodyBytes.isNotEmpty()) String(bodyBytes, Charsets.UTF_8) else ""

            if (path == "/health" && method == "GET") {
                val cfg = readConfig()
                writeJson(
                    out, 200,
                    JSONObject()
                        .put("ok", true)
                        .put("app", "Surface4Touch")
                        .put("version", appVersion())
                        .put("port", PORT)
                        .put("host", cfg.host)
                        .put("user", cfg.user)
                        .put("connMode", cfg.connMode)
                        .put("tokenRequired", false)
                )
                return
            }

            // Strictly bound to 127.0.0.1 and explicitly gated by the in-app KI-Bridge switch.
            // If a caller supplies a token, validate it; otherwise allow local Omalauncher Linux access directly.
            val provided = headers["x-bridge-token"] ?: query["token"] ?: ""
            if (provided.isNotBlank() && provided != bridgeToken) {
                writeJson(out, 401, JSONObject().put("ok", false).put("error", "Ungültiger Bridge-Token"))
                return
            }

            val reqJson = try {
                if (bodyText.isNotBlank()) JSONObject(bodyText) else JSONObject()
            } catch (_: Throwable) {
                JSONObject()
            }

            dispatch(method, path, query, reqJson, out)
        } catch (t: Throwable) {
            try {
                writeJson(
                    sock.getOutputStream(),
                    500,
                    JSONObject().put("ok", false).put("error", t.message ?: "Interner Bridge-Fehler")
                )
            } catch (_: Throwable) {
            }
        } finally {
            try {
                sock.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun dispatch(
        method: String,
        path: String,
        query: Map<String, String>,
        body: JSONObject,
        out: OutputStream
    ) = runBlocking {
        val cfg = readConfig()
        when {
            path == "/status" && method == "GET" -> {
                val st = ssh.fetchMonitorStatus(cfg)
                val dg = if (st.online) ssh.fetchDiag(cfg) else null
                val dims = if (st.online) ssh.fetchScreenDimensions(cfg) else null
                val resp = JSONObject()
                    .put("ok", st.online)
                    .put("connMode", cfg.connMode)
                    .put("host", cfg.host)
                    .put("sshPort", cfg.sshPort)
                    .put("user", cfg.user)
                    .put("hostname", st.hostname)
                    .put("kernel", st.kernel)
                    .put("touchOk", st.touchOk)
                    .put("iptsdActive", st.iptsdActive)
                if (dg != null && dg.ok) {
                    resp.put(
                        "diag",
                        JSONObject()
                            .put("tempC", dg.tempC)
                            .put("cpuPct", dg.cpuPct)
                            .put("cpuFreqMhz", dg.cpuFreqMhz)
                            .put("cpuCores", dg.cpuCores)
                            .put("cpuThreads", dg.cpuThreads)
                            .put("ramAvailGb", dg.ramAvailGb)
                            .put("ramTotalGb", dg.ramTotalGb)
                            .put("batPct", dg.batPct)
                            .put("acOnline", dg.acOnline)
                            .put("profile", dg.profile)
                            .put("wifiSsid", dg.ssid)
                            .put("bt", dg.bt)
                            .put("marvellFix", dg.marvellFix)
                            .put("wakeHook", dg.wakeHook)
                    )
                }
                if (dims != null) {
                    resp.put("screen", JSONObject().put("width", dims.width).put("height", dims.height))
                }
                writeJson(out, 200, resp)
            }

            path == "/connect" && method == "POST" -> {
                val baseWifi = cfg.wifiHost.takeIf { it.isNotBlank() && it != "127.0.0.1" } ?: "192.168.178.99"
                var updated: ConnectionConfig? = null
                if (ssh.probeAdbTunnel(cfg.monitorPort)) {
                    updated = cfg.copy(host = "127.0.0.1", sshPort = 2222, connMode = "ADB")
                } else {
                    val usbIp = ssh.findUsbTetherHost(cfg.monitorPort)
                    if (usbIp != null) {
                        updated = cfg.copy(host = usbIp, sshPort = 22, connMode = "USB")
                    } else {
                        val directCfg = cfg.copy(host = baseWifi, wifiHost = baseWifi, sshPort = 22, connMode = "WLAN")
                        if (ssh.fetchMonitorStatus(directCfg).online) {
                            updated = directCfg
                        } else {
                            val found = ssh.findWifiSurfaceHost(baseWifi, cfg.monitorPort)
                            if (found != null) {
                                updated = cfg.copy(host = found, wifiHost = found, sshPort = 22, connMode = "WLAN")
                            }
                        }
                    }
                }
                if (updated != null) {
                    saveConfig(updated)
                    ssh.disconnect()
                    publishDescriptor()
                    val st = ssh.fetchMonitorStatus(updated)
                    writeJson(
                        out, 200,
                        JSONObject()
                            .put("ok", st.online)
                            .put("connMode", updated.connMode)
                            .put("host", updated.host)
                            .put("hostname", st.hostname)
                    )
                } else {
                    writeJson(
                        out, 503,
                        JSONObject()
                            .put("ok", false)
                            .put("error", "Kein Surface über ADB, USB oder WLAN erreichbar")
                    )
                }
            }

            path == "/exec" && method == "POST" -> {
                val cmd = body.optString("cmd", "")
                if (cmd.isBlank()) {
                    writeJson(out, 400, JSONObject().put("ok", false).put("error", "cmd fehlt"))
                    return@runBlocking
                }
                val useSudo = body.optBoolean("sudo", false)
                val timeoutMs = body.optInt("timeoutMs", 15000).coerceIn(1000, 60000)
                val res = if (useSudo) {
                    ssh.execSudo(cfg, cmd, timeoutMs = timeoutMs)
                } else {
                    ssh.exec(cfg, cmd, timeoutMs = timeoutMs)
                }
                writeJson(
                    out, 200,
                    JSONObject()
                        .put("ok", res.exitCode == 0)
                        .put("exitCode", res.exitCode)
                        .put("stdout", res.stdout)
                        .put("stderr", res.stderr)
                )
            }

            path == "/screenshot" && method == "GET" -> {
                val scale = query["scale"]?.toFloatOrNull()?.coerceIn(0.15f, 1.0f) ?: 0.55f
                val quality = query["quality"]?.toIntOrNull()?.coerceIn(20, 95) ?: 75
                val bytes = ssh.captureLiveFrame(cfg, scale, quality)
                if (bytes != null && bytes.isNotEmpty()) {
                    val isPng = bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()
                    writeRaw(out, 200, if (isPng) "image/png" else "image/jpeg", bytes)
                } else {
                    writeJson(out, 502, JSONObject().put("ok", false).put("error", "Screenshot fehlgeschlagen"))
                }
            }

            path == "/screen" && method == "GET" -> {
                val dims = ssh.fetchScreenDimensions(cfg)
                val py = """
import json, subprocess
def run(cmd):
    try:
        return json.loads(subprocess.check_output(cmd, text=True, timeout=2))
    except Exception:
        return None
aw = run(["hyprctl", "activewindow", "-j"]) or {}
cls = run(["hyprctl", "clients", "-j"]) or []
wins = []
for w in cls:
    wins.append({
        "title": w.get("title", ""),
        "class": w.get("class", ""),
        "workspace": (w.get("workspace") or {}).get("id", 0),
        "at": w.get("at", []),
        "size": w.get("size", []),
        "focused": w.get("address") == aw.get("address")
    })
print(json.dumps({
    "active": {"title": aw.get("title", ""), "class": aw.get("class", ""), "at": aw.get("at", []), "size": aw.get("size", [])},
    "windows": wins
}, ensure_ascii=False))
""".trimIndent()
                val res = ssh.exec(cfg, "export HYPRLAND_INSTANCE_SIGNATURE=\$(ls /run/user/\$(id -u)/hypr/ 2>/dev/null | head -n1); python3 -c ${ssh.shQuote(py)}", timeoutMs = 5000)
                val j = try {
                    JSONObject(res.stdout.trim())
                } catch (_: Throwable) {
                    JSONObject()
                }
                j.put("ok", true)
                j.put("width", dims.width)
                j.put("height", dims.height)
                writeJson(out, 200, j)
            }

            path == "/tap" && method == "POST" -> {
                val x = body.optInt("x", -1)
                val y = body.optInt("y", -1)
                val button = body.optString("button", "left")
                if (x < 0 || y < 0) {
                    writeJson(out, 400, JSONObject().put("ok", false).put("error", "x und y erforderlich"))
                    return@runBlocking
                }
                val ok = ssh.tapAtScreenPoint(cfg, x, y, button)
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/move" && method == "POST" -> {
                val dx = body.optInt("dx", 0)
                val dy = body.optInt("dy", 0)
                val ok = ssh.sendInput(cfg, "/move", JSONObject().put("dx", dx).put("dy", dy))
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/click" && method == "POST" -> {
                val button = body.optString("button", "left")
                val ok = ssh.sendInput(cfg, "/click", JSONObject().put("button", button))
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/scroll" && method == "POST" -> {
                val dy = body.optInt("dy", -3)
                val ok = ssh.sendInput(cfg, "/scroll", JSONObject().put("dy", dy))
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/type" && method == "POST" -> {
                val text = body.optString("text", "")
                val enter = body.optBoolean("enter", false)
                var ok = if (text.isNotEmpty()) {
                    ssh.sendInput(cfg, "/type", JSONObject().put("text", text))
                } else true
                if (ok && enter) {
                    ok = ssh.sendInput(cfg, "/key", JSONObject().put("key", "Return"))
                }
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/key" && method == "POST" -> {
                val key = body.optString("key", "")
                if (key.isBlank()) {
                    writeJson(out, 400, JSONObject().put("ok", false).put("error", "key fehlt"))
                    return@runBlocking
                }
                val ok = ssh.sendInput(cfg, "/key", JSONObject().put("key", key))
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/action" && method == "POST" -> {
                val action = body.optString("action", "")
                if (action.isBlank()) {
                    writeJson(out, 400, JSONObject().put("ok", false).put("error", "action fehlt"))
                    return@runBlocking
                }
                val ok = ssh.runQuickDesktopAction(cfg, action)
                writeJson(out, 200, JSONObject().put("ok", ok))
            }

            path == "/menu" && method == "POST" -> {
                val runCmd = body.optString("run", "")
                val action = body.optString("action", "")
                val parent = body.optString("parent", "root")
                val q = body.optString("query", "")
                when {
                    runCmd.isNotBlank() -> {
                        val ok = ssh.runOmarchyMenuItem(cfg, runCmd)
                        writeJson(out, 200, JSONObject().put("ok", ok))
                    }
                    action.isNotBlank() -> {
                        val arg = body.optString("arg", "root")
                        val ok = ssh.runOmarchyAction(cfg, action, arg)
                        writeJson(out, 200, JSONObject().put("ok", ok))
                    }
                    else -> {
                        val res = ssh.fetchOmarchyMenu(cfg, parent, q)
                        val arr = JSONArray()
                        res.items.forEach { item ->
                            arr.put(
                                JSONObject()
                                    .put("id", item.id)
                                    .put("label", item.label)
                                    .put("kind", item.kind)
                                    .put("action", item.action)
                                    .put("target", item.target)
                            )
                        }
                        writeJson(
                            out, 200,
                            JSONObject()
                                .put("ok", res.ok)
                                .put("parent", res.parent)
                                .put("parentLabel", res.parentLabel)
                                .put("items", arr)
                        )
                    }
                }
            }

            path == "/files" && method == "GET" -> {
                val dir = query["dir"]?.takeIf { it.isNotBlank() } ?: "/home/${cfg.user}"
                val res = ssh.listRemoteFiles(cfg, dir)
                val arr = JSONArray()
                res.items.forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("name", e.name)
                            .put("path", e.path)
                            .put("isDir", e.isDir)
                            .put("size", e.sizeText)
                    )
                }
                writeJson(
                    out, 200,
                    JSONObject()
                        .put("ok", res.ok)
                        .put("dir", res.dir)
                        .put("error", res.error)
                        .put("items", arr)
                )
            }

            path == "/open" && method == "POST" -> {
                val target = body.optString("path", "")
                if (target.isBlank()) {
                    writeJson(out, 400, JSONObject().put("ok", false).put("error", "path fehlt"))
                    return@runBlocking
                }
                val res = ssh.openOnSurface(cfg, target)
                writeJson(
                    out, 200,
                    JSONObject()
                        .put("ok", res.exitCode == 0)
                        .put("exitCode", res.exitCode)
                        .put("stdout", res.stdout)
                        .put("stderr", res.stderr)
                )
            }

            path == "/agent" && method == "POST" -> {
                val agent = body.optString("agent", "agy")
                val prompt = body.optString("prompt", "")
                if (prompt.isBlank()) {
                    writeJson(out, 400, JSONObject().put("ok", false).put("error", "prompt fehlt"))
                    return@runBlocking
                }
                val res = ssh.launchAgentCliOnSurface(cfg, agent, prompt)
                writeJson(
                    out, 200,
                    JSONObject()
                        .put("ok", res.exitCode == 0)
                        .put("exitCode", res.exitCode)
                        .put("stdout", res.stdout)
                        .put("stderr", res.stderr)
                )
            }

            else -> {
                writeJson(out, 404, JSONObject().put("ok", false).put("error", "Unbekannter Endpunkt: $method $path"))
            }
        }
    }

    private fun readLineAscii(ins: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = ins.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 8192) break
        }
        return baos.toString("UTF-8")
    }

    private fun readExact(ins: BufferedInputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = ins.read(buf, off, len - off)
            if (n <= 0) break
            off += n
        }
        return if (off == len) buf else buf.copyOf(off)
    }

    private fun parseQuery(qs: String): Map<String, String> {
        if (qs.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        qs.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = try { URLDecoder.decode(pair.substring(0, idx), "UTF-8") } catch (_: Throwable) { pair.substring(0, idx) }
                val v = try { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") } catch (_: Throwable) { pair.substring(idx + 1) }
                map[k] = v
            }
        }
        return map
    }

    private fun statusReason(code: Int): String = when (code) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        else -> "Error"
    }

    private fun writeJson(out: OutputStream, code: Int, json: JSONObject) {
        writeRaw(out, code, "application/json; charset=utf-8", json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeRaw(out: OutputStream, code: Int, contentType: String, payload: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 $code ${statusReason(code)}\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${payload.size}\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(Charsets.US_ASCII)
        out.write(header)
        out.write(payload)
        out.flush()
    }
}
