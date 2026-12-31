package de.mikebrot.surface4touch.net

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import de.mikebrot.surface4touch.model.AuthPromptInfo
import de.mikebrot.surface4touch.model.ConnectionConfig
import de.mikebrot.surface4touch.model.DiagData
import de.mikebrot.surface4touch.model.DiscoveredHost
import de.mikebrot.surface4touch.model.MonitorStatus
import de.mikebrot.surface4touch.model.OmarchyMenuItem
import de.mikebrot.surface4touch.model.OmarchyMenuResult
import de.mikebrot.surface4touch.model.RemoteFileEntry
import de.mikebrot.surface4touch.model.RemoteFilesResult
import de.mikebrot.surface4touch.model.ScreenDimensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.security.Security
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.Vector
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

data class ExecResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
)

class SshManager {

    companion object {
        init {
            try {
                Security.removeProvider("BC")
                Security.insertProviderAt(BouncyCastleProvider(), 1)
            } catch (_: Throwable) {
            }
        }

        private const val ENV_PREFIX =
            "export XDG_RUNTIME_DIR=/run/user/\$(id -u); " +
                "export WAYLAND_DISPLAY=\$(ls /run/user/\$(id -u)/wayland-* 2>/dev/null | grep -v lock | head -n1 | xargs -r basename); " +
                "[ -z \"\$WAYLAND_DISPLAY\" ] && export WAYLAND_DISPLAY=wayland-1; " +
                "export DISPLAY=:0; " +
                "export HYPRLAND_INSTANCE_SIGNATURE=\$(ls /run/user/\$(id -u)/hypr/ 2>/dev/null | head -n1); " +
                "export OMARCHY_PATH=\"\$HOME/omarchy\"; " +
                "export PATH=\"\$OMARCHY_PATH/bin:\$HOME/.local/state/omarchy/agent-accounts/bin:\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH\"; "
    }

    private val lock = Any()
    private val sessionGen = AtomicLong(0)
    private val disconnectExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ssh-disconnect").apply { isDaemon = true }
    }
    @Volatile
    private var session: Session? = null
    @Volatile
    private var activeKey: String = ""

    fun disconnect() {
        sessionGen.incrementAndGet()
        val old = session
        session = null
        activeKey = ""
        if (old != null) {
            disconnectExecutor.execute {
                try {
                    old.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun configFingerprint(cfg: ConnectionConfig): String {
        return "${cfg.user}@${cfg.host}:${cfg.sshPort}|${cfg.useKeyAuth}|${cfg.password.hashCode()}|${cfg.privateKeyPem.hashCode()}"
    }

    @Throws(Exception::class)
    private fun ensureSession(cfg: ConnectionConfig, timeoutMs: Int = 5000): Session {
        synchronized(lock) {
            val gen = sessionGen.get()
            val fp = configFingerprint(cfg)
            val existing = session
            if (existing != null && existing.isConnected && activeKey == fp) {
                return existing
            }
            try {
                existing?.disconnect()
            } catch (_: Throwable) {
            }
            session = null

            val jsch = JSch()
            if (cfg.useKeyAuth && cfg.privateKeyPem.isNotBlank()) {
                val keyBytes = cfg.privateKeyPem.trim().toByteArray(Charsets.UTF_8)
                val passBytes = if (cfg.keyPassphrase.isNotEmpty()) {
                    cfg.keyPassphrase.toByteArray(Charsets.UTF_8)
                } else {
                    null
                }
                jsch.addIdentity("surface-key", keyBytes, null, passBytes)
            }

            val newSession = jsch.getSession(cfg.user, cfg.host, cfg.sshPort)
            if (!cfg.useKeyAuth && cfg.password.isNotEmpty()) {
                newSession.setPassword(cfg.password)
            }
            val props = Properties()
            props["StrictHostKeyChecking"] = "no"
            props["PreferredAuthentications"] = if (cfg.useKeyAuth) {
                "publickey,password,keyboard-interactive"
            } else {
                "password,keyboard-interactive,publickey"
            }
            newSession.setConfig(props)
            newSession.serverAliveInterval = 15000
            newSession.serverAliveCountMax = 3
            newSession.connect(timeoutMs)

            if (sessionGen.get() != gen) {
                try {
                    newSession.disconnect()
                } catch (_: Throwable) {
                }
                throw IOException("Verbindung wurde getrennt")
            }

            session = newSession
            activeKey = fp
            return newSession
        }
    }

    suspend fun exec(
        cfg: ConnectionConfig,
        command: String,
        stdin: String? = null,
        timeoutMs: Int = 15000
    ): ExecResult = withContext(Dispatchers.IO) {
        try {
            val sess = ensureSession(cfg)
            val ch = sess.openChannel("exec") as ChannelExec
            ch.setCommand(command)
            val stdout = ByteArrayOutputStream()
            val stderr = ByteArrayOutputStream()
            ch.setOutputStream(stdout)
            ch.setErrStream(stderr)
            val remoteIn: OutputStream? = if (stdin != null) {
                ch.getOutputStream()
            } else {
                null
            }
            ch.connect(5000)
            if (stdin != null && remoteIn != null) {
                remoteIn.write(stdin.toByteArray(Charsets.UTF_8))
                remoteIn.flush()
                remoteIn.close()
            }
            val start = System.currentTimeMillis()
            while (!ch.isClosed && System.currentTimeMillis() - start < timeoutMs) {
                Thread.sleep(25)
            }
            val exitCode = if (ch.isClosed) ch.exitStatus else -1
            ch.disconnect()
            ExecResult(
                exitCode = exitCode,
                stdout = stdout.toString("UTF-8"),
                stderr = stderr.toString("UTF-8")
            )
        } catch (e: Exception) {
            disconnect()
            ExecResult(-1, "", e.message ?: "SSH-Fehler")
        }
    }

    suspend fun execRawBytes(
        cfg: ConnectionConfig,
        command: String,
        timeoutMs: Int = 12000
    ): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val sess = ensureSession(cfg)
            val ch = sess.openChannel("exec") as ChannelExec
            ch.setCommand(command)
            val stdout = ByteArrayOutputStream()
            ch.outputStream = stdout
            ch.connect(5000)
            val start = System.currentTimeMillis()
            while (!ch.isClosed && System.currentTimeMillis() - start < timeoutMs) {
                Thread.sleep(25)
            }
            ch.disconnect()
            val bytes = stdout.toByteArray()
            if (bytes.isNotEmpty()) bytes else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun execSudo(
        cfg: ConnectionConfig,
        script: String,
        timeoutMs: Int = 30000
    ): ExecResult {
        val sudoPass = cfg.effectiveSudoPassword
        return if (sudoPass.isNotEmpty()) {
            val escapedScript = shQuote(script)
            exec(
                cfg = cfg,
                command = "sudo -S -p '' bash -c $escapedScript",
                stdin = "$sudoPass\n",
                timeoutMs = timeoutMs
            )
        } else {
            exec(
                cfg = cfg,
                command = "sudo -n bash -c ${shQuote(script)}",
                timeoutMs = timeoutMs
            )
        }
    }

    suspend fun fetchMonitorStatus(cfg: ConnectionConfig): MonitorStatus = withContext(Dispatchers.IO) {
        try {
            val url = URL("http://${cfg.host}:${cfg.monitorPort}/status")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
                requestMethod = "GET"
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext MonitorStatus(online = false)
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val j = JSONObject(body)
            val devs = mutableListOf<String>()
            val arr = j.optJSONArray("touchDevices") ?: JSONArray()
            for (i in 0 until arr.length()) {
                devs.add(arr.optString(i))
            }
            MonitorStatus(
                online = j.optBoolean("online", false),
                touchOk = j.optBoolean("touchOk", false),
                isSurfaceKernel = j.optBoolean("isSurfaceKernel", false),
                iptsdActive = j.optBoolean("iptsdActive", false),
                iptsdStatus = j.optString("iptsdStatus", "unbekannt"),
                touchFound = j.optBoolean("touchFound", false),
                touchDevices = devs,
                kernel = j.optString("kernel", ""),
                hostname = j.optString("hostname", cfg.host)
            )
        } catch (_: Exception) {
            MonitorStatus(online = false)
        }
    }

    suspend fun fetchDiag(cfg: ConnectionConfig): DiagData {
        val py = """
import glob, json, os, subprocess, time
def run(cmd):
    try:
        return subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, timeout=2).stdout.strip()
    except Exception:
        return ""
def rd(path, default=""):
    try:
        with open(path) as f:
            return f.read().strip()
    except Exception:
        return default
def cpu_times():
    try:
        parts = open("/proc/stat").readline().split()[1:]
        vals = [int(x) for x in parts[:8]]
        idle = vals[3] + (vals[4] if len(vals) > 4 else 0)
        return sum(vals), idle
    except Exception:
        return 0, 0
t1, i1 = cpu_times()
time.sleep(0.15)
t2, i2 = cpu_times()
cpu_pct = round(((t2 - t1) - (i2 - i1)) * 100 / (t2 - t1)) if (t2 - t1) > 0 else 0
cpu_pct = max(0, min(100, cpu_pct))
core_freqs = []
for p in sorted(glob.glob("/sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq"), key=lambda s: int(s.split("/cpu")[2].split("/")[0])):
    try:
        khz = int(rd(p, "0") or 0)
        if khz > 0:
            core_freqs.append(round(khz / 1000.0))
    except Exception:
        pass
cpu_freq_mhz = round(sum(core_freqs) / len(core_freqs)) if core_freqs else 0
core_pairs = set()
for p in glob.glob("/sys/devices/system/cpu/cpu[0-9]*/topology/core_id"):
    d = os.path.dirname(p)
    try:
        core_pairs.add((int(rd(os.path.join(d, "physical_package_id"), "0")), int(rd(p, "0"))))
    except Exception:
        pass
cpu_threads = os.cpu_count() or len(core_freqs)
cpu_cores = len(core_pairs) if core_pairs else cpu_threads
mem_total_kb = 0
mem_avail_kb = 0
try:
    for line in open("/proc/meminfo"):
        if line.startswith("MemTotal:"):
            mem_total_kb = int(line.split()[1])
        elif line.startswith("MemAvailable:"):
            mem_avail_kb = int(line.split()[1])
except Exception:
    pass
ram_total_gb = round(mem_total_kb / 1048576.0, 1) if mem_total_kb > 0 else 0.0
ram_avail_gb = round(mem_avail_kb / 1048576.0, 1) if mem_avail_kb > 0 else 0.0
temp_c = 0
for z in sorted(os.listdir("/sys/class/thermal")) if os.path.isdir("/sys/class/thermal") else []:
    zp = os.path.join("/sys/class/thermal", z)
    if rd(os.path.join(zp, "type")) == "x86_pkg_temp":
        try:
            temp_c = int(rd(os.path.join(zp, "temp"), "0")) // 1000
            break
        except Exception:
            pass
nt = rd("/sys/devices/system/cpu/intel_pstate/no_turbo", "0")
gov = rd("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "")
cap = int(rd("/sys/class/power_supply/BAT1/capacity", "0") or 0)
bst = rd("/sys/class/power_supply/BAT1/status", "Unknown")
ac = rd("/sys/class/power_supply/ADP1/online", "0") == "1"
pw = round(int(rd("/sys/class/power_supply/BAT1/power_now", "0") or 0) / 1000000, 1)
ef = int(rd("/sys/class/power_supply/BAT1/energy_full", "0") or 0)
ed = int(rd("/sys/class/power_supply/BAT1/energy_full_design", "1") or 1)
cyc = int(rd("/sys/class/power_supply/BAT1/cycle_count", "0") or 0)
hp = round(ef * 100 / ed) if ed > 0 else 0
ssid_out = run(["nmcli", "-t", "-f", "active,ssid", "dev", "wifi"])
ssid = next((l.split(":", 1)[1] for l in ssid_out.splitlines() if l.startswith("yes:")), "")
btd = [l.split(" ", 2)[2] for l in run(["bluetoothctl", "devices", "Connected"]).splitlines() if len(l.split(" ", 2)) >= 3]
usbs = [l.strip() for l in run(["lsblk", "-ndo", "NAME,SIZE,TRAN,MODEL"]).splitlines() if " usb " in " " + l + " "]
auto_active = run(["systemctl", "is-active", "surface-auto-cool"]) == "active"
auto_conf = rd("/etc/surface-auto-cool.conf", "")
auto_cool_ok = auto_active and ("ENABLED=true" in auto_conf)
auto_gov_ok = auto_active and ("AUTO_GOV=true" in auto_conf)
boot_def = "linux-surface" in rd("/etc/default/limine", "")
bt_audio_ok = os.path.exists(os.path.expanduser("~/.config/pipewire/pipewire.conf.d/51-surface-smooth-audio.conf"))
bt_prio_ok = run(["systemctl", "--user", "is-active", "surface-audio-priority.timer"]) == "active"
adb_bridge_ok = run(["systemctl", "--user", "is-active", "surface-adb-bridge.timer"]) == "active"
print(json.dumps({
    "ok": True,
    "tempC": temp_c,
    "cpuPct": cpu_pct,
    "cpuFreqMhz": cpu_freq_mhz,
    "cpuCores": cpu_cores,
    "cpuThreads": cpu_threads,
    "cpuCoreFreqsMhz": core_freqs,
    "ramAvailGb": ram_avail_gb,
    "ramTotalGb": ram_total_gb,
    "turboOn": nt == "0",
    "gov": gov,
    "profile": run(["powerprofilesctl", "get"]),
    "thermald": run(["systemctl", "is-active", "thermald"]) == "active",
    "bt": run(["systemctl", "is-active", "bluetooth"]) == "active",
    "marvellFix": os.path.exists("/etc/modprobe.d/surface-marvell.conf"),
    "wakeHook": os.path.exists("/usr/lib/systemd/system-sleep/surface-resume.sh"),
    "wifiPs": "on" in run(["iw", "dev", "wlp1s0", "get", "power_save"]),
    "bootDefault": boot_def,
    "autoCoolInstalled": auto_cool_ok,
    "autoGovInstalled": auto_gov_ok,
    "btAudioFix": bt_audio_ok and bt_prio_ok,
    "adbBridge": adb_bridge_ok,
    "batPct": cap,
    "batStatus": bst,
    "acOnline": ac,
    "powerW": pw,
    "batHealth": hp,
    "batCycles": cyc,
    "ssid": ssid,
    "btDevs": btd[:4],
    "usbDisks": usbs[:4],
}))
""".trimIndent()
        val res = exec(cfg, "python3 -", stdin = py, timeoutMs = 8000)
        if (res.exitCode != 0 || res.stdout.isBlank()) return DiagData(ok = false)
        return try {
            val j = JSONObject(res.stdout.trim())
            val btArr = j.optJSONArray("btDevs") ?: JSONArray()
            val usbArr = j.optJSONArray("usbDisks") ?: JSONArray()
            val freqArr = j.optJSONArray("cpuCoreFreqsMhz") ?: JSONArray()
            DiagData(
                ok = j.optBoolean("ok", false),
                tempC = j.optInt("tempC", 0),
                cpuPct = j.optInt("cpuPct", 0),
                cpuFreqMhz = j.optInt("cpuFreqMhz", 0),
                cpuCores = j.optInt("cpuCores", 0),
                cpuThreads = j.optInt("cpuThreads", 0),
                cpuCoreFreqsMhz = List(freqArr.length()) { freqArr.optInt(it, 0) }.filter { it > 0 },
                ramAvailGb = j.optDouble("ramAvailGb", 0.0),
                ramTotalGb = j.optDouble("ramTotalGb", 0.0),
                turboOn = j.optBoolean("turboOn", false),
                gov = j.optString("gov", ""),
                profile = j.optString("profile", ""),
                thermald = j.optBoolean("thermald", false),
                bt = j.optBoolean("bt", false),
                marvellFix = j.optBoolean("marvellFix", false),
                wakeHook = j.optBoolean("wakeHook", false),
                wifiPs = j.optBoolean("wifiPs", false),
                bootDefault = j.optBoolean("bootDefault", false),
                autoCoolInstalled = j.optBoolean("autoCoolInstalled", false),
                autoGovInstalled = j.optBoolean("autoGovInstalled", false),
                btAudioFix = j.optBoolean("btAudioFix", false),
                adbBridge = j.optBoolean("adbBridge", false),
                batPct = j.optInt("batPct", 0),
                batStatus = j.optString("batStatus", "Unknown"),
                acOnline = j.optBoolean("acOnline", false),
                powerW = j.optDouble("powerW", 0.0),
                batHealth = j.optInt("batHealth", 0),
                batCycles = j.optInt("batCycles", 0),
                ssid = j.optString("ssid", ""),
                btDevs = List(btArr.length()) { btArr.optString(it) },
                usbDisks = List(usbArr.length()) { usbArr.optString(it) }
            )
        } catch (_: Exception) {
            DiagData(ok = false)
        }
    }

    suspend fun sendInput(cfg: ConnectionConfig, path: String, payload: JSONObject): Boolean {
        val cmd = "curl -sf -m 1 -X POST -H 'Content-Type: application/json' --data-binary @- http://127.0.0.1:8798$path"
        val res = exec(cfg, cmd, stdin = payload.toString(), timeoutMs = 3000)
        return res.exitCode == 0
    }

    suspend fun fetchOmarchyMenu(cfg: ConnectionConfig, parentId: String, query: String): OmarchyMenuResult {
        val py = """
import json, os, re, sys
parent = sys.argv[1] or "root"
query = (sys.argv[2] if len(sys.argv) > 2 else "").strip().lower()
def load_jsonc(path):
    if not os.path.exists(path):
        return {}
    raw = open(path, encoding="utf-8", errors="ignore").read()
    lines = [l for l in raw.splitlines() if not l.lstrip().startswith("//")]
    txt = re.sub(r",(\s*[}\]])", r"\1", "\n".join(lines))
    try:
        d = json.loads(txt)
        return d.get("items", d) if isinstance(d, dict) else {}
    except Exception:
        return {}
base = os.path.expanduser("~/omarchy/default/omarchy/omarchy-menu.jsonc")
ext  = os.path.expanduser("~/.config/omarchy/extensions/omarchy-menu.jsonc")
i18n_path = os.path.expanduser("~/omarchy/default/i18n/de/menu.json")
merged = {}
for src in (load_jsonc(base), load_jsonc(ext)):
    for k, v in src.items():
        if isinstance(v, dict):
            cur = dict(merged.get(k, {}))
            cur.update(v)
            merged[k] = cur
i18n = {}
if os.path.exists(i18n_path):
    try:
        i18n = json.load(open(i18n_path, encoding="utf-8"))
    except Exception:
        pass
has_children = set()
for k, v in merged.items():
    p = v.get("parent")
    if p is None:
        p = k.rsplit(".", 1)[0] if "." in k else "root"
    has_children.add(p)
items = []
for k, v in merged.items():
    if k == "root":
        continue
    p = v.get("parent")
    if p is None:
        p = k.rsplit(".", 1)[0] if "." in k else "root"
    label = (i18n.get(k, {}).get("label") if isinstance(i18n.get(k), dict) else None) or v.get("label") or k
    action = v.get("action") or ""
    target = v.get("target") or ""
    is_menu = (not action) and (not target) and (k in has_children)
    if k == "apps":
        is_menu = False
    entry = {
        "id": k, "parent": p, "label": label, "enLabel": v.get("label") or k,
        "kind": "menu" if is_menu else ("link" if target else "action"),
        "action": action, "target": target
    }
    if query:
        if query in (label + " " + entry["enLabel"] + " " + k).lower():
            items.append(entry)
    elif p == parent:
        items.append(entry)
parent_label = (i18n.get(parent, {}).get("label") if isinstance(i18n.get(parent), dict) else None) or merged.get(parent, {}).get("label") or ("Omarchy Menü" if parent == "root" else parent)
up_parent = "" if parent == "root" else (parent.rsplit(".", 1)[0] if "." in parent else "root")
print(json.dumps({"ok": True, "parent": parent, "parentLabel": parent_label, "up": up_parent, "items": items[:60]}, ensure_ascii=False))
""".trimIndent()
        val res = exec(cfg, "python3 - ${shQuote(parentId)} ${shQuote(query)}", stdin = py, timeoutMs = 8000)
        if (res.exitCode != 0 || res.stdout.isBlank()) return OmarchyMenuResult(ok = false, parent = parentId)
        return try {
            val j = JSONObject(res.stdout.trim())
            val arr = j.optJSONArray("items") ?: JSONArray()
            val list = List(arr.length()) { idx ->
                val o = arr.getJSONObject(idx)
                OmarchyMenuItem(
                    id = o.optString("id"),
                    parent = o.optString("parent"),
                    label = o.optString("label"),
                    kind = o.optString("kind"),
                    action = o.optString("action"),
                    target = o.optString("target")
                )
            }
            OmarchyMenuResult(
                ok = j.optBoolean("ok", false),
                parent = j.optString("parent", parentId),
                parentLabel = j.optString("parentLabel", "Omarchy Menü"),
                up = j.optString("up", ""),
                items = list
            )
        } catch (_: Exception) {
            OmarchyMenuResult(ok = false, parent = parentId)
        }
    }

    suspend fun runOmarchyAction(cfg: ConnectionConfig, action: String, arg: String = "root"): Boolean {
        val safeArg = arg.replace(Regex("[^a-zA-Z0-9._-]"), "").ifBlank { "root" }
        val inner = when (action) {
            "menu" -> "omarchy-shell shell toggle omarchy.menu '{\"menu\":\"root\"}' >/dev/null 2>&1 &"
            "summon" -> "omarchy-shell shell summon omarchy.menu '{\"menu\":\"$safeArg\"}' >/dev/null 2>&1 &"
            "hide" -> "omarchy-shell shell hide omarchy.menu >/dev/null 2>&1 &"
            else -> return false
        }
        return exec(cfg, "$ENV_PREFIX $inner", timeoutMs = 5000).exitCode == 0
    }

    suspend fun runOmarchyMenuItem(cfg: ConnectionConfig, actionCmd: String): Boolean {
        if (actionCmd.isBlank()) return false
        val cmd = "$ENV_PREFIX setsid nohup bash -lc ${shQuote(actionCmd)} >/dev/null 2>&1 </dev/null &"
        return exec(cfg, cmd, timeoutMs = 5000).exitCode == 0
    }

    suspend fun captureScreenshot(cfg: ConnectionConfig): ByteArray? {
        return execRawBytes(cfg, "$ENV_PREFIX grim -s 0.35 -t png -", timeoutMs = 10000)
    }

    suspend fun captureLiveFrame(
        cfg: ConnectionConfig,
        scale: Float = 0.35f,
        quality: Int = 60
    ): ByteArray? {
        val s = String.format(Locale.US, "%.2f", scale)
        val cmd = "$ENV_PREFIX grim -s $s -t jpeg -q $quality - 2>/dev/null || grim -s $s -t png -"
        return execRawBytes(cfg, cmd, timeoutMs = 8000)
    }

    /**
     * High-speed persistent SSH live frame stream using a single open exec channel.
     * Avoids per-frame SSH/shell startup overhead for smooth real-time screen viewing.
     */
    suspend fun streamLiveFrames(
        cfg: ConnectionConfig,
        scale: Float,
        quality: Int,
        minIntervalMs: Long,
        onFrame: (ByteArray) -> Unit
    ) = withContext(Dispatchers.IO) {
        val s = String.format(Locale.US, "%.2f", scale)
        val delaySec = String.format(Locale.US, "%.3f", minIntervalMs / 1000.0)
        val py = """
import struct, subprocess, sys, time
scale = "$s"
qual = "$quality"
min_dt = $delaySec
out = sys.stdout.buffer
use_jpeg = True
while True:
    t0 = time.monotonic()
    cmd = ["grim", "-s", scale, "-t", "jpeg", "-q", qual, "-"] if use_jpeg else ["grim", "-s", scale, "-t", "png", "-"]
    try:
        r = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=4)
        data = r.stdout
        if (r.returncode != 0 or not data) and use_jpeg:
            use_jpeg = False
            r = subprocess.run(["grim", "-s", scale, "-t", "png", "-"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=4)
            data = r.stdout
        if data:
            out.write(struct.pack(">I", len(data)))
            out.write(data)
            out.flush()
    except BrokenPipeError:
        break
    except Exception:
        time.sleep(0.3)
    dt = time.monotonic() - t0
    if min_dt > dt:
        time.sleep(min_dt - dt)
""".trimIndent()

        var ch: ChannelExec? = null
        try {
            val sess = ensureSession(cfg)
            ch = sess.openChannel("exec") as ChannelExec
            ch.setCommand("$ENV_PREFIX python3 -u -c ${shQuote(py)}")
            val din = DataInputStream(ch.inputStream)
            ch.connect(5000)

            while (currentCoroutineContext().isActive && !ch.isClosed) {
                val len = try {
                    din.readInt()
                } catch (_: EOFException) {
                    break
                }
                if (len <= 0 || len > 12 * 1024 * 1024) break
                val bytes = ByteArray(len)
                din.readFully(bytes)
                withContext(Dispatchers.Main.immediate) {
                    onFrame(bytes)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        } finally {
            try {
                ch?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun detectAuthPrompt(cfg: ConnectionConfig): AuthPromptInfo? {
        val py = """
import json, subprocess
try:
    out = subprocess.check_output(["hyprctl", "activewindow", "-j"], text=True, timeout=2)
    w = json.loads(out)
    cls = (w.get("class") or w.get("initialClass") or "").strip()
    title = (w.get("title") or w.get("initialTitle") or "").strip()
    addr = (w.get("address") or "").strip()
    low = (cls + " " + title).lower()
    keys = ("polkit", "pinentry", "authenticat", "authentifiz", "passwort", "password", "berechtigung", "sudo")
    if addr and any(k in low for k in keys):
        print(json.dumps({"addr": addr, "title": title, "cls": cls}, ensure_ascii=False))
except Exception:
    pass
""".trimIndent()
        val res = exec(cfg, "$ENV_PREFIX python3 -c ${shQuote(py)}", timeoutMs = 3000)
        if (res.exitCode != 0 || res.stdout.isBlank()) return null
        return try {
            val j = JSONObject(res.stdout.trim())
            val addr = j.optString("addr", "")
            if (addr.isBlank()) null else AuthPromptInfo(
                address = addr,
                title = j.optString("title", "Admin-Authentifizierung"),
                appClass = j.optString("cls", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun setSurfaceAudioMuted(cfg: ConnectionConfig, muted: Boolean): Boolean {
        val v = if (muted) "1" else "0"
        return exec(cfg, "$ENV_PREFIX wpctl set-mute @DEFAULT_AUDIO_SINK@ $v >/dev/null 2>&1", timeoutMs = 4000).exitCode == 0
    }

    suspend fun fetchScreenDimensions(cfg: ConnectionConfig): ScreenDimensions {
        val py = """
import json, subprocess
try:
    out = subprocess.check_output(["hyprctl", "monitors", "-j"], text=True, timeout=3)
    mons = json.loads(out)
    m = next((x for x in mons if x.get("focused")), mons[0] if mons else None)
    if m:
        sc = float(m.get("scale", 1.0) or 1.0)
        w = int(round(float(m.get("width", 1368)) / sc))
        h = int(round(float(m.get("height", 912)) / sc))
        print(json.dumps({"w": max(1, w), "h": max(1, h)}))
except Exception:
    pass
""".trimIndent()
        val res = exec(cfg, "$ENV_PREFIX python3 -c ${shQuote(py)}", timeoutMs = 5000)
        if (res.exitCode == 0 && res.stdout.isNotBlank()) {
            try {
                val j = JSONObject(res.stdout.trim())
                val w = j.optInt("w", 1368)
                val h = j.optInt("h", 912)
                if (w > 100 && h > 100) return ScreenDimensions(w, h)
            } catch (_: Exception) {
            }
        }
        return ScreenDimensions()
    }

    suspend fun tapAtScreenPoint(
        cfg: ConnectionConfig,
        x: Int,
        y: Int,
        button: String = "left"
    ): Boolean {
        val safeBtn = when (button) {
            "right", "double", "middle" -> button
            else -> "left"
        }
        val py = """
import json, subprocess, time, urllib.request
tx, ty, btn = $x, $y, "$safeBtn"
def post(path, data):
    req = urllib.request.Request(
        "http://127.0.0.1:8798" + path,
        json.dumps(data).encode("utf-8"),
        {"Content-Type": "application/json"},
    )
    urllib.request.urlopen(req, timeout=2).read()
def cur_pos():
    out = subprocess.check_output(["hyprctl", "cursorpos"], text=True, timeout=2)
    a, b = out.split(",")
    return int(a.strip()), int(b.strip())
try:
    subprocess.run(["hyprctl", "dispatch", "movecursor", str(tx), str(ty)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=1)
except Exception:
    pass
try:
    for _ in range(28):
        cx, cy = cur_pos()
        dx, dy = tx - cx, ty - cy
        if abs(dx) <= 8 and abs(dy) <= 8:
            break
        sx = max(-48, min(48, int(dx * 0.35)))
        sy = max(-48, min(48, int(dy * 0.35)))
        if sx == 0 and dx != 0:
            sx = 1 if dx > 0 else -1
        if sy == 0 and dy != 0:
            sy = 1 if dy > 0 else -1
        post("/move", {"dx": sx, "dy": sy})
        time.sleep(0.022)
except Exception:
    pass
post("/click", {"button": btn})
""".trimIndent()
        return exec(cfg, "$ENV_PREFIX python3 -", stdin = py, timeoutMs = 6000).exitCode == 0
    }

    suspend fun runQuickDesktopAction(cfg: ConnectionConfig, action: String): Boolean {
        val inner = when (action) {
            "vol_down" -> "wpctl set-volume @DEFAULT_AUDIO_SINK@ 5%- >/dev/null 2>&1"
            "vol_up" -> "wpctl set-volume -l 1.5 @DEFAULT_AUDIO_SINK@ 5%+ >/dev/null 2>&1"
            "vol_mute" -> "wpctl set-mute @DEFAULT_AUDIO_SINK@ toggle >/dev/null 2>&1"
            "bright_dn" -> "brightnessctl set 10%- >/dev/null 2>&1"
            "bright_up" -> "brightnessctl set 10%+ >/dev/null 2>&1"
            "media_play" -> "playerctl play-pause >/dev/null 2>&1"
            "ws_prev" -> "hyprctl dispatch workspace e-1 >/dev/null 2>&1"
            "ws_next" -> "hyprctl dispatch workspace e+1 >/dev/null 2>&1"
            "fullscreen" -> "hyprctl dispatch fullscreen 1 >/dev/null 2>&1"
            "close" -> "hyprctl dispatch killactive >/dev/null 2>&1"
            "lock" -> "setsid nohup omarchy-lock-screen >/dev/null 2>&1 </dev/null &"
            "menu" -> "omarchy-shell shell toggle omarchy.menu '{\"menu\":\"root\"}' >/dev/null 2>&1 &"
            "terminal" -> "setsid nohup xdg-terminal-exec >/dev/null 2>&1 </dev/null &"
            else -> return false
        }
        return exec(cfg, "$ENV_PREFIX $inner", timeoutMs = 5000).exitCode == 0
    }

    suspend fun launchAgentCliOnSurface(
        cfg: ConnectionConfig,
        agentName: String,
        prompt: String
    ): ExecResult {
        val safeAgent = when (agentName) {
            "claude", "opencode" -> agentName
            else -> "agy"
        }
        val runBody = when (safeAgent) {
            "claude" -> """
                if ! command -v claude >/dev/null 2>&1; then
                  echo "claude CLI nicht gefunden."
                elif [ -n "${'$'}PROMPT" ]; then
                  claude "${'$'}PROMPT"
                else
                  claude
                fi
            """.trimIndent()
            "opencode" -> """
                if ! command -v opencode >/dev/null 2>&1; then
                  echo "opencode CLI nicht gefunden."
                elif [ -n "${'$'}PROMPT" ]; then
                  opencode --prompt "${'$'}PROMPT"
                else
                  opencode
                fi
            """.trimIndent()
            else -> """
                if ! command -v agy >/dev/null 2>&1; then
                  echo "Antigravity CLI (agy) nicht gefunden."
                elif [ -n "${'$'}PROMPT" ]; then
                  agy -i "${'$'}PROMPT"
                else
                  agy
                fi
            """.trimIndent()
        }
        val innerScript = """
            export PATH="${'$'}HOME/.local/state/omarchy/agent-accounts/bin:${'$'}HOME/.local/share/mise/shims:${'$'}HOME/.local/bin:${'$'}PATH"
            PROMPT=${'$'}(cat "${'$'}1" 2>/dev/null || true)
            rm -f "${'$'}1"
            $runBody
            exec "${'$'}{SHELL:-bash}"
        """.trimIndent()
        val script = """
            $ENV_PREFIX
            PFILE=${'$'}(mktemp /tmp/surface4touch-agent.XXXXXX)
            cat > "${'$'}PFILE"
            launch_term() {
              if command -v xdg-terminal-exec >/dev/null 2>&1; then
                setsid nohup xdg-terminal-exec "${'$'}@" >/dev/null 2>&1 </dev/null &
              elif command -v ghostty >/dev/null 2>&1; then
                setsid nohup ghostty -e "${'$'}@" >/dev/null 2>&1 </dev/null &
              elif command -v alacritty >/dev/null 2>&1; then
                setsid nohup alacritty -e "${'$'}@" >/dev/null 2>&1 </dev/null &
              elif command -v kitty >/dev/null 2>&1; then
                setsid nohup kitty "${'$'}@" >/dev/null 2>&1 </dev/null &
              elif command -v foot >/dev/null 2>&1; then
                setsid nohup foot "${'$'}@" >/dev/null 2>&1 </dev/null &
              else
                echo "Kein Terminal-Emulator auf dem Surface gefunden" >&2
                rm -f "${'$'}PFILE"
                return 1
              fi
            }
            launch_term bash -lc ${shQuote(innerScript)} _ "${'$'}PFILE"
            sleep 0.15
        """.trimIndent()
        return exec(cfg, script, stdin = prompt.trim(), timeoutMs = 10000)
    }

    @Throws(Exception::class)
    fun openSftpChannel(cfg: ConnectionConfig): ChannelSftp {
        val sess = ensureSession(cfg)
        val sftp = sess.openChannel("sftp") as ChannelSftp
        sftp.connect(5000)
        return sftp
    }

    suspend fun downloadRemoteBytes(
        cfg: ConnectionConfig,
        remotePath: String,
        maxBytes: Long = 25L * 1024 * 1024
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val sess = ensureSession(cfg)
            val sftp = sess.openChannel("sftp") as ChannelSftp
            sftp.connect(5000)
            try {
                val attrs = sftp.stat(remotePath)
                if (attrs.size > maxBytes) {
                    error("Bild zu groß für Vorschau (> 25 MB)")
                }
                val out = ByteArrayOutputStream()
                sftp.get(remotePath, out)
                out.toByteArray()
            } finally {
                sftp.disconnect()
            }
        }
    }

    suspend fun extractRemoteArchive(
        cfg: ConnectionConfig,
        archivePath: String,
        targetDir: String
    ): ExecResult {
        val payload = JSONObject()
            .put("archive", archivePath)
            .put("target", targetDir)
            .toString()
        val py = """
import json, os, shutil, subprocess, sys, tarfile, zipfile
data = json.loads(sys.stdin.read())
arc = data["archive"]
dest = data["target"]
low = arc.lower()
if low.endswith(".zip"):
    with zipfile.ZipFile(arc, "r") as zf:
        zf.extractall(dest)
elif low.endswith((".tar.gz", ".tgz", ".tar.xz", ".tar.bz2", ".tar")):
    with tarfile.open(arc, "r:*") as tf:
        tf.extractall(dest)
elif low.endswith((".7z", ".rar")):
    exe = shutil.which("7z") or shutil.which("7za") or shutil.which("unrar")
    if not exe:
        sys.stderr.write("Kein 7z/unrar auf dem Surface installiert\n")
        sys.exit(1)
    cmd = [exe, "x", "-y", f"-o{dest}", arc] if "7z" in os.path.basename(exe) else [exe, "x", "-o+", arc, dest]
    r = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if r.returncode != 0:
        sys.stderr.write(r.stderr or "Entpacken fehlgeschlagen\n")
        sys.exit(r.returncode)
else:
    sys.stderr.write("Archivformat nicht unterstützt\n")
    sys.exit(1)
""".trimIndent()
        return exec(cfg, "python3 -c ${shQuote(py)}", stdin = payload, timeoutMs = 120000)
    }

    suspend fun compressRemoteEntries(
        cfg: ConnectionConfig,
        sources: List<String>,
        targetDir: String,
        zipName: String
    ): ExecResult {
        if (sources.isEmpty()) return ExecResult(1, "", "Keine Auswahl")
        val cleanZip = zipName.trim().let { if (it.endsWith(".zip", true)) it else "$it.zip" }
        val payload = JSONObject()
            .put("sources", JSONArray(sources))
            .put("dest", if (targetDir == "/") "/$cleanZip" else "${targetDir.trimEnd('/')}/$cleanZip")
            .toString()
        val py = """
import json, os, sys, zipfile
data = json.loads(sys.stdin.read())
dest = data["dest"]
if os.path.exists(dest):
    base, ext = os.path.splitext(dest)
    n = 2
    while os.path.exists(f"{base}_{n}{ext}"):
        n += 1
    dest = f"{base}_{n}{ext}"
with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as zf:
    for src in data["sources"]:
        if os.path.isdir(src):
            parent = os.path.dirname(src.rstrip("/"))
            for root, dirs, files in os.walk(src):
                if not dirs and not files:
                    rel = os.path.relpath(root, parent)
                    zf.writestr(rel + "/", "")
                for fn in files:
                    fp = os.path.join(root, fn)
                    if os.path.isfile(fp):
                        zf.write(fp, os.path.relpath(fp, parent))
        elif os.path.isfile(src):
            zf.write(src, os.path.basename(src))
print(os.path.basename(dest))
""".trimIndent()
        return exec(cfg, "python3 -c ${shQuote(py)}", stdin = payload, timeoutMs = 120000)
    }

    suspend fun listRemoteFiles(cfg: ConnectionConfig, dir: String): RemoteFilesResult = withContext(Dispatchers.IO) {
        try {
            val sess = ensureSession(cfg)
            val sftp = sess.openChannel("sftp") as ChannelSftp
            sftp.connect(5000)
            val rawDir = dir.ifBlank { "/home/${cfg.user}" }.trim()
            val targetDir = if (rawDir == "/") "/" else rawDir.trimEnd('/').ifBlank { "/" }
            val dateFmt = SimpleDateFormat("dd.MM.yy HH:mm", Locale.GERMANY)
            @Suppress("UNCHECKED_CAST")
            val entries = sftp.ls(targetDir) as Vector<ChannelSftp.LsEntry>
            val items = mutableListOf<RemoteFileEntry>()
            for (e in entries) {
                val name = e.filename
                if (name == "." || name == "..") continue
                val isDir = e.attrs.isDir
                val fullPath = if (targetDir == "/") "/$name" else "$targetDir/$name"
                val sizeBytes = if (isDir) 0L else e.attrs.size
                val sizeText = if (isDir) "" else formatBytes(sizeBytes)
                val mEpoch = e.attrs.mTime.toLong()
                val mText = if (mEpoch > 0L) dateFmt.format(Date(mEpoch * 1000L)) else ""
                val perms = e.attrs.permissionsString ?: ""
                items.add(
                    RemoteFileEntry(
                        name = name,
                        path = fullPath,
                        isDir = isDir,
                        sizeBytes = sizeBytes,
                        sizeText = sizeText,
                        modifiedEpoch = mEpoch,
                        modifiedText = mText,
                        permissions = perms
                    )
                )
            }
            sftp.disconnect()
            items.sortWith(compareByDescending<RemoteFileEntry> { it.isDir }.thenBy { it.name.lowercase() })

            val parent = if (targetDir == "/") "/" else targetDir.trimEnd('/').substringBeforeLast('/', "").ifBlank { "/" }
            val dfRes = exec(cfg, "df -BG / | tail -n 1 | awk '{print \$3\" \"\$2\" \"\$5\" \"\$4}'; [ -d /run/media/\$(whoami) ] && echo /run/media/\$(whoami) || echo /run/media", timeoutMs = 4000)
            var used = 0
            var total = 0
            var pct = 0
            var freeText = ""
            var mediaDir = "/run/media"
            val lines = dfRes.stdout.trim().lines()
            if (lines.isNotEmpty()) {
                val parts = lines[0].trim().split(Regex("\\s+"))
                if (parts.size >= 3) {
                    used = parts[0].removeSuffix("G").toIntOrNull() ?: 0
                    total = parts[1].removeSuffix("G").toIntOrNull() ?: 0
                    pct = parts[2].removeSuffix("%").toIntOrNull() ?: 0
                    if (parts.size >= 4) {
                        val avail = parts[3].removeSuffix("G").toIntOrNull()
                        if (avail != null) freeText = "$avail GB frei"
                    }
                }
            }
            if (lines.size >= 2 && lines[1].isNotBlank()) {
                mediaDir = lines[1].trim()
            }

            RemoteFilesResult(
                ok = true,
                dir = targetDir,
                parent = parent,
                diskUsedGb = used,
                diskTotalGb = total,
                diskPct = pct,
                diskFreeText = freeText,
                mediaDir = mediaDir,
                items = items
            )
        } catch (e: Exception) {
            RemoteFilesResult(ok = false, dir = dir, error = e.message ?: "SFTP-Fehler")
        }
    }

    suspend fun copyRemoteEntries(
        cfg: ConnectionConfig,
        sources: List<String>,
        targetDir: String
    ): ExecResult {
        if (sources.isEmpty()) return ExecResult(0, "", "")
        val payload = JSONObject()
            .put("target", targetDir)
            .put("sources", JSONArray(sources))
            .toString()
        val py = """
import json, os, subprocess, sys
data = json.loads(sys.stdin.read())
dest = data["target"]
if not os.path.isdir(dest):
    sys.stderr.write("Zielordner existiert nicht: " + dest + "\n")
    sys.exit(1)
for src in data["sources"]:
    if not os.path.exists(src) and not os.path.islink(src):
        sys.stderr.write("Quelle nicht gefunden: " + src + "\n")
        sys.exit(1)
    base = os.path.basename(src.rstrip("/"))
    dst = os.path.join(dest, base)
    src_real = os.path.realpath(src)
    dest_real = os.path.realpath(dest)
    if os.path.isdir(src) and (dest_real == src_real or dest_real.startswith(src_real + os.sep)):
        sys.stderr.write("Ordner kann nicht in sich selbst kopiert werden: " + base + "\n")
        sys.exit(1)
    if os.path.exists(dst) or os.path.islink(dst):
        n = 1
        if os.path.isdir(src) or "." not in base or base.startswith("."):
            cand = os.path.join(dest, base + "_kopie")
            while os.path.exists(cand) or os.path.islink(cand):
                n += 1
                cand = os.path.join(dest, f"{base}_kopie_{n}")
        else:
            stem, ext = base.rsplit(".", 1)
            cand = os.path.join(dest, f"{stem}_kopie.{ext}")
            while os.path.exists(cand) or os.path.islink(cand):
                n += 1
                cand = os.path.join(dest, f"{stem}_kopie_{n}.{ext}")
        dst = cand
    r = subprocess.run(["cp", "-a", "--", src, dst], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if r.returncode != 0:
        sys.stderr.write(r.stderr or f"Kopieren fehlgeschlagen: {base}\n")
        sys.exit(r.returncode)
""".trimIndent()
        return exec(cfg, "python3 -c ${shQuote(py)}", stdin = payload, timeoutMs = 120000)
    }

    suspend fun moveRemoteEntries(
        cfg: ConnectionConfig,
        sources: List<String>,
        targetDir: String
    ): ExecResult {
        if (sources.isEmpty()) return ExecResult(0, "", "")
        val payload = JSONObject()
            .put("target", targetDir)
            .put("sources", JSONArray(sources))
            .toString()
        val py = """
import json, os, subprocess, sys
data = json.loads(sys.stdin.read())
dest = data["target"]
if not os.path.isdir(dest):
    sys.stderr.write("Zielordner existiert nicht: " + dest + "\n")
    sys.exit(1)
for src in data["sources"]:
    if not os.path.exists(src) and not os.path.islink(src):
        sys.stderr.write("Quelle nicht gefunden: " + src + "\n")
        sys.exit(1)
    base = os.path.basename(src.rstrip("/"))
    dst = os.path.join(dest, base)
    if os.path.abspath(src) == os.path.abspath(dst):
        continue
    src_real = os.path.realpath(src)
    dest_real = os.path.realpath(dest)
    if os.path.isdir(src) and (dest_real == src_real or dest_real.startswith(src_real + os.sep)):
        sys.stderr.write("Ordner kann nicht in sich selbst verschoben werden: " + base + "\n")
        sys.exit(1)
    if os.path.exists(dst) or os.path.islink(dst):
        sys.stderr.write("Ziel existiert bereits: " + base + "\n")
        sys.exit(1)
    r = subprocess.run(["mv", "--", src, dst], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if r.returncode != 0:
        sys.stderr.write(r.stderr or f"Verschieben fehlgeschlagen: {base}\n")
        sys.exit(r.returncode)
""".trimIndent()
        return exec(cfg, "python3 -c ${shQuote(py)}", stdin = payload, timeoutMs = 120000)
    }

    suspend fun renameRemoteEntry(
        cfg: ConnectionConfig,
        oldPath: String,
        newName: String
    ): ExecResult {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.contains("/") || clean == "." || clean == "..") {
            return ExecResult(1, "", "Ungültiger Name")
        }
        val parent = oldPath.trimEnd('/').substringBeforeLast('/', "").ifBlank { "/" }
        val newPath = if (parent == "/") "/$clean" else "$parent/$clean"
        if (newPath == oldPath) return ExecResult(0, "", "")
        val cmd = "if [ -e ${shQuote(newPath)} ] || [ -L ${shQuote(newPath)} ]; then echo 'Ziel existiert bereits' >&2; exit 1; fi; mv -- ${shQuote(oldPath)} ${shQuote(newPath)}"
        return exec(cfg, cmd, timeoutMs = 15000)
    }

    suspend fun deleteRemoteEntries(
        cfg: ConnectionConfig,
        paths: List<String>
    ): ExecResult {
        val safe = paths.filter { it.isNotBlank() && it.trimEnd('/').isNotEmpty() }
        if (safe.isEmpty()) return ExecResult(1, "", "Ungültiger Pfad")
        val joined = safe.joinToString(" ") { shQuote(it) }
        return exec(cfg, "rm -rf -- $joined", timeoutMs = 60000)
    }

    suspend fun createRemoteDir(
        cfg: ConnectionConfig,
        parentDir: String,
        name: String
    ): ExecResult {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains("/") || clean == "." || clean == "..") {
            return ExecResult(1, "", "Ungültiger Ordnername")
        }
        val target = if (parentDir == "/") "/$clean" else "${parentDir.trimEnd('/')}/$clean"
        return exec(cfg, "mkdir -p -- ${shQuote(target)}", timeoutMs = 10000)
    }

    suspend fun createRemoteFile(
        cfg: ConnectionConfig,
        parentDir: String,
        name: String
    ): ExecResult {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains("/") || clean == "." || clean == "..") {
            return ExecResult(1, "", "Ungültiger Dateiname")
        }
        val target = if (parentDir == "/") "/$clean" else "${parentDir.trimEnd('/')}/$clean"
        val cmd = "if [ -e ${shQuote(target)} ]; then echo 'Datei existiert bereits' >&2; exit 1; fi; touch -- ${shQuote(target)}"
        return exec(cfg, cmd, timeoutMs = 10000)
    }

    suspend fun readRemoteTextFile(
        cfg: ConnectionConfig,
        path: String,
        maxBytes: Int = 131072
    ): ExecResult {
        return exec(cfg, "head -c $maxBytes -- ${shQuote(path)}", timeoutMs = 10000)
    }

    suspend fun writeRemoteTextFile(
        cfg: ConnectionConfig,
        path: String,
        content: String
    ): ExecResult {
        return exec(cfg, "cat > ${shQuote(path)}", stdin = content, timeoutMs = 15000)
    }

    suspend fun openOnSurface(cfg: ConnectionConfig, path: String): ExecResult {
        val qPath = shQuote(path)
        val script = """
            $ENV_PREFIX
            TARGET=$qPath
            DIR=${'$'}(dirname -- "${'$'}TARGET")
            cd "${'$'}DIR" 2>/dev/null || true
            LOW=${'$'}(printf '%s' "${'$'}TARGET" | tr '[:upper:]' '[:lower:]')
            case "${'$'}LOW" in
              *.desktop)
                if command -v gio >/dev/null 2>&1; then
                  setsid nohup gio launch "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                elif command -v gtk-launch >/dev/null 2>&1; then
                  setsid nohup gtk-launch "${'$'}(basename -- "${'$'}TARGET" .desktop)" >/dev/null 2>&1 </dev/null &
                else
                  setsid nohup xdg-open "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                fi
                ;;
              *.appimage)
                chmod +x "${'$'}TARGET" 2>/dev/null || true
                setsid nohup "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                ;;
              *)
                setsid nohup xdg-open "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                ;;
            esac
            sleep 0.15
        """.trimIndent()
        return exec(cfg, script, timeoutMs = 10000)
    }

    suspend fun executeOnSurface(cfg: ConnectionConfig, path: String, isDir: Boolean): ExecResult {
        val qPath = shQuote(path)
        val script = if (isDir) {
            """
                $ENV_PREFIX
                cd $qPath 2>/dev/null || exit 1
                if command -v xdg-terminal-exec >/dev/null 2>&1; then
                  setsid nohup xdg-terminal-exec >/dev/null 2>&1 </dev/null &
                elif command -v ghostty >/dev/null 2>&1; then
                  setsid nohup ghostty >/dev/null 2>&1 </dev/null &
                elif command -v alacritty >/dev/null 2>&1; then
                  setsid nohup alacritty >/dev/null 2>&1 </dev/null &
                elif command -v kitty >/dev/null 2>&1; then
                  setsid nohup kitty >/dev/null 2>&1 </dev/null &
                elif command -v foot >/dev/null 2>&1; then
                  setsid nohup foot >/dev/null 2>&1 </dev/null &
                else
                  setsid nohup xdg-open $qPath >/dev/null 2>&1 </dev/null &
                fi
                sleep 0.15
            """.trimIndent()
        } else {
            """
                $ENV_PREFIX
                TARGET=$qPath
                DIR=${'$'}(dirname -- "${'$'}TARGET")
                cd "${'$'}DIR" 2>/dev/null || true
                launch_term() {
                  if command -v xdg-terminal-exec >/dev/null 2>&1; then
                    setsid nohup xdg-terminal-exec "${'$'}@" >/dev/null 2>&1 </dev/null &
                  elif command -v ghostty >/dev/null 2>&1; then
                    setsid nohup ghostty -e "${'$'}@" >/dev/null 2>&1 </dev/null &
                  elif command -v alacritty >/dev/null 2>&1; then
                    setsid nohup alacritty -e "${'$'}@" >/dev/null 2>&1 </dev/null &
                  elif command -v kitty >/dev/null 2>&1; then
                    setsid nohup kitty "${'$'}@" >/dev/null 2>&1 </dev/null &
                  elif command -v foot >/dev/null 2>&1; then
                    setsid nohup foot "${'$'}@" >/dev/null 2>&1 </dev/null &
                  else
                    setsid nohup "${'$'}@" >/dev/null 2>&1 </dev/null &
                  fi
                }
                LOW=${'$'}(printf '%s' "${'$'}TARGET" | tr '[:upper:]' '[:lower:]')
                case "${'$'}LOW" in
                  *.appimage)
                    chmod +x "${'$'}TARGET" 2>/dev/null || true
                    setsid nohup "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                    ;;
                  *.desktop)
                    if command -v gio >/dev/null 2>&1; then
                      setsid nohup gio launch "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                    else
                      setsid nohup xdg-open "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                    fi
                    ;;
                  *.sh)
                    launch_term bash -lc 'bash "${'$'}1"; rc=${'$'}?; echo ""; echo "--- Fertig (Exit ${'$'}rc) ---"; read -rp "Enter zum Schliessen..."' _ "${'$'}TARGET"
                    ;;
                  *.py)
                    launch_term bash -lc 'python3 "${'$'}1"; rc=${'$'}?; echo ""; echo "--- Fertig (Exit ${'$'}rc) ---"; read -rp "Enter zum Schliessen..."' _ "${'$'}TARGET"
                    ;;
                  *.exe|*.msi)
                    if command -v wine >/dev/null 2>&1; then
                      setsid nohup wine "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                    else
                      setsid nohup xdg-open "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                    fi
                    ;;
                  *)
                    if [ -x "${'$'}TARGET" ]; then
                      HEAD2=${'$'}(head -c 2 "${'$'}TARGET" 2>/dev/null || true)
                      if [ "${'$'}HEAD2" = "#!" ]; then
                        launch_term bash -lc '"${'$'}1"; rc=${'$'}?; echo ""; echo "--- Fertig (Exit ${'$'}rc) ---"; read -rp "Enter zum Schliessen..."' _ "${'$'}TARGET"
                      else
                        setsid nohup "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                      fi
                    else
                      setsid nohup xdg-open "${'$'}TARGET" >/dev/null 2>&1 </dev/null &
                    fi
                    ;;
                esac
                sleep 0.15
            """.trimIndent()
        }
        return exec(cfg, script, timeoutMs = 10000)
    }

    suspend fun downloadFile(cfg: ConnectionConfig, remotePath: String, destOut: OutputStream): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sess = ensureSession(cfg)
                val sftp = sess.openChannel("sftp") as ChannelSftp
                sftp.connect(5000)
                try {
                    sftp.get(remotePath, destOut)
                } finally {
                    sftp.disconnect()
                }
            }
        }

    suspend fun uploadFile(cfg: ConnectionConfig, remoteDir: String, fileName: String, srcIn: InputStream): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sess = ensureSession(cfg)
                val sftp = sess.openChannel("sftp") as ChannelSftp
                sftp.connect(5000)
                try {
                    val dest = if (remoteDir == "/") "/$fileName" else "$remoteDir/$fileName"
                    sftp.put(srcIn, dest)
                } finally {
                    sftp.disconnect()
                }
            }
        }

    suspend fun uploadLocalEntriesToRemote(
        cfg: ConnectionConfig,
        localSources: List<String>,
        remoteTargetDir: String,
        onProgress: (Float, String) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val srcFiles = localSources.map { File(it) }.filter { it.exists() }
            if (srcFiles.isEmpty()) error("Keine lokalen Quelldateien gefunden")

            val totalBytes = srcFiles.sumOf { f ->
                if (f.isFile) f.length().coerceAtLeast(1L)
                else f.walkTopDown().filter { it.isFile }.sumOf { it.length().coerceAtLeast(1L) }.coerceAtLeast(1L)
            }.coerceAtLeast(1L)
            var doneBytes = 0L

            val sess = ensureSession(cfg)
            val sftp = sess.openChannel("sftp") as ChannelSftp
            sftp.connect(5000)
            try {
                fun ensureRemoteDir(path: String) {
                    try {
                        val st = sftp.stat(path)
                        if (st.isDir) return
                    } catch (_: Throwable) {
                    }
                    try {
                        sftp.mkdir(path)
                    } catch (_: Throwable) {
                    }
                }

                fun uploadTree(local: File, remParent: String) {
                    val cleanParent = if (remParent == "/") "" else remParent.trimEnd('/')
                    val remPath = "$cleanParent/${local.name}"
                    if (local.isDirectory) {
                        ensureRemoteDir(remPath)
                        local.listFiles()?.forEach { child ->
                            uploadTree(child, remPath)
                        }
                    } else {
                        val buf = ByteArray(64 * 1024)
                        FileInputStream(local).use { ins ->
                            sftp.put(remPath).use { outs ->
                                while (true) {
                                    val n = ins.read(buf)
                                    if (n <= 0) break
                                    outs.write(buf, 0, n)
                                    doneBytes += n
                                    onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), local.name)
                                }
                            }
                        }
                    }
                }

                var count = 0
                for (f in srcFiles) {
                    onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), f.name)
                    uploadTree(f, remoteTargetDir)
                    count++
                }
                onProgress(1f, "Fertig")
                count
            } finally {
                sftp.disconnect()
            }
        }
    }

    suspend fun downloadRemoteEntriesToLocal(
        cfg: ConnectionConfig,
        remoteSources: List<RemoteFileEntry>,
        localTargetDir: String,
        onProgress: (Float, String) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (remoteSources.isEmpty()) error("Keine Auswahl")
            val destRoot = File(localTargetDir)
            if (!destRoot.exists() && !destRoot.mkdirs()) {
                error("Zielordner konnte nicht erstellt werden: $localTargetDir")
            }

            val sess = ensureSession(cfg)
            val sftp = sess.openChannel("sftp") as ChannelSftp
            sftp.connect(5000)
            try {
                data class TransferFile(val remotePath: String, val localFile: File, val size: Long, val name: String)
                val filesToGet = mutableListOf<TransferFile>()

                fun collectRemote(remPath: String, isDir: Boolean, localTarget: File, name: String) {
                    if (isDir) {
                        localTarget.mkdirs()
                        @Suppress("UNCHECKED_CAST")
                        val entries = sftp.ls(remPath) as Vector<ChannelSftp.LsEntry>
                        for (e in entries) {
                            val fn = e.filename
                            if (fn == "." || fn == "..") continue
                            val childRem = if (remPath == "/") "/$fn" else "${remPath.trimEnd('/')}/$fn"
                            collectRemote(childRem, e.attrs.isDir, File(localTarget, fn), fn)
                        }
                    } else {
                        val sz = try {
                            sftp.stat(remPath).size.coerceAtLeast(1L)
                        } catch (_: Throwable) {
                            1L
                        }
                        filesToGet.add(TransferFile(remPath, localTarget, sz, name))
                    }
                }

                for (entry in remoteSources) {
                    var target = File(destRoot, entry.name)
                    if (target.exists()) {
                        target = LocalFileManager.uniqueCopyTarget(destRoot, entry.name, entry.isDir)
                    }
                    collectRemote(entry.path, entry.isDir, target, entry.name)
                }

                val totalBytes = filesToGet.sumOf { it.size }.coerceAtLeast(1L)
                var doneBytes = 0L
                val buf = ByteArray(64 * 1024)

                for (tf in filesToGet) {
                    tf.localFile.parentFile?.mkdirs()
                    onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), tf.name)
                    sftp.get(tf.remotePath).use { ins ->
                        FileOutputStream(tf.localFile).use { outs ->
                            while (true) {
                                val n = ins.read(buf)
                                if (n <= 0) break
                                outs.write(buf, 0, n)
                                doneBytes += n
                                onProgress((doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f), tf.name)
                            }
                        }
                    }
                }
                onProgress(1f, "Fertig")
                remoteSources.size
            } finally {
                sftp.disconnect()
            }
        }
    }

    private fun probeMonitorEndpoint(ip: String, monitorPort: Int, timeoutMs: Int): Boolean {
        return try {
            val conn = (URL("http://$ip:$monitorPort/status").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
            }
            val ok = if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                JSONObject(body).optBoolean("online", false)
            } else {
                false
            }
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }

    suspend fun probeAdbTunnel(monitorPort: Int = 8799): Boolean = withContext(Dispatchers.IO) {
        probeMonitorEndpoint("127.0.0.1", monitorPort, 1000)
    }

    suspend fun runAdbPair(cfg: ConnectionConfig, addr: String, code: String): ExecResult {
        val cmd = "adb pair ${shQuote(addr.trim())} ${shQuote(code.trim())} 2>&1; ~/.local/bin/surface-adb-bridge 2>/dev/null || true"
        return exec(cfg, cmd, timeoutMs = 15000)
    }

    suspend fun runAdbConnect(cfg: ConnectionConfig, addr: String): ExecResult {
        val cmd = "adb connect ${shQuote(addr.trim())} 2>&1; ~/.local/bin/surface-adb-bridge 2>/dev/null || true"
        return exec(cfg, cmd, timeoutMs = 12000)
    }

    private fun probeMonitorInfo(ip: String, monitorPort: Int, timeoutMs: Int): DiscoveredHost? {
        return try {
            val conn = (URL("http://$ip:$monitorPort/status").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
            }
            val found = if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val j = JSONObject(body)
                if (j.optBoolean("online", false)) {
                    val hn = j.optString("hostname", ip).ifBlank { ip }
                    DiscoveredHost(ip = ip, name = hn, kind = "surface")
                } else null
            } else null
            conn.disconnect()
            found
        } catch (_: Exception) {
            null
        }
    }

    private fun probeSshHost(ip: String, timeoutMs: Int = 420): DiscoveredHost? {
        val sock = Socket()
        return try {
            sock.connect(InetSocketAddress(ip, 22), timeoutMs)
            sock.soTimeout = timeoutMs
            val buf = ByteArray(128)
            val n = try { sock.getInputStream().read(buf) } catch (_: Exception) { 0 }
            val banner = if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim() else ""
            if (!banner.startsWith("SSH-")) return null
            val hn = try {
                val h = InetAddress.getByName(ip).canonicalHostName
                if (h != ip) h else ip
            } catch (_: Exception) { ip }
            val low = "$hn $banner".lowercase()
            val kind = if (low.contains("omarchy") || low.contains("surface") || low.contains("arch")) "omarchy" else "ssh"
            DiscoveredHost(ip = ip, name = hn, kind = kind)
        } catch (_: Exception) {
            null
        } finally {
            try { sock.close() } catch (_: Exception) {}
        }
    }

    suspend fun scanWifiHosts(preferredHost: String, monitorPort: Int = 8799): List<DiscoveredHost> = withContext(Dispatchers.IO) {
        val prefixes = mutableListOf<String>()
        var myIp = ""
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                val name = iface.name.lowercase()
                if (name == "lo" || name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("ncm") || name.startsWith("rmnet") || name.startsWith("tun")) {
                    continue
                }
                val isWifi = name.startsWith("wlan") || name.startsWith("wifi") || name.startsWith("swlan")
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress && a.isSiteLocalAddress) {
                        val ip = a.hostAddress ?: continue
                        val prefix = ip.substringBeforeLast('.')
                        if (isWifi) {
                            prefixes.add(0, prefix)
                            myIp = ip
                        } else {
                            prefixes.add(prefix)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        val targets = linkedSetOf<String>()
        if (preferredHost.isNotBlank() && preferredHost != "127.0.0.1") {
            targets.add(preferredHost)
        }
        for (prefix in prefixes.distinct()) {
            for (last in 1..254) {
                val cand = "$prefix.$last"
                if (cand != myIp) targets.add(cand)
            }
        }

        val sem = Semaphore(56)
        val results = coroutineScope {
            targets.map { cand ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        probeMonitorInfo(cand, monitorPort, 380) ?: probeSshHost(cand, 380)
                    }
                }
            }.awaitAll().filterNotNull()
        }

        results.sortedWith(
            compareBy<DiscoveredHost>(
                { when (it.kind) { "surface" -> 0; "omarchy" -> 1; else -> 2 } },
                { it.ip != preferredHost },
                { it.ip }
            )
        ).take(12)
    }

    suspend fun findWifiSurfaceHost(preferredHost: String, monitorPort: Int = 8799): String? {
        return scanWifiHosts(preferredHost, monitorPort).firstOrNull()?.ip
    }

    suspend fun findUsbTetherHost(monitorPort: Int = 8799): String? = withContext(Dispatchers.IO) {
        try {
            val prefixes = mutableListOf<String>()
            var myIp = ""
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                val name = iface.name.lowercase()
                if (name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("ncm")) {
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val a = addrs.nextElement()
                        if (a is Inet4Address && !a.isLoopbackAddress) {
                            val ip = a.hostAddress ?: continue
                            myIp = ip
                            prefixes.add(ip.substringBeforeLast('.'))
                        }
                    }
                }
            }
            val sem = Semaphore(48)
            for (prefix in prefixes.distinct()) {
                val found = coroutineScope {
                    (2..254).map { last ->
                        val cand = "$prefix.$last"
                        async(Dispatchers.IO) {
                            if (cand == myIp) null
                            else sem.withPermit {
                                if (probeMonitorEndpoint(cand, monitorPort, 320)) cand else null
                            }
                        }
                    }.awaitAll().firstOrNull { it != null }
                }
                if (found != null) return@withContext found
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
            else -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun shQuote(s: String): String = "'" + s.replace("'", "'\"'\"'") + "'"
}
