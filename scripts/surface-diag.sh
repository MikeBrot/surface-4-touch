#!/usr/bin/env bash
# Collects live Surface Pro diagnostics + installed-fix flags over multiplexed SSH as JSON.
# Usage: surface-diag <user> <host>
set -euo pipefail

USER_NAME="${1:-oparchy}"
HOST_IP="${2:-192.168.178.99}"
KEY="/root/.ssh/surface_ed25519"
SSH_PORT=22
[[ "$HOST_IP" == "127.0.0.1" ]] && SSH_PORT=2222
CTL="/tmp/surface-ctl-${USER_NAME}@${HOST_IP}-${SSH_PORT}"

ssh -i "$KEY" -p "$SSH_PORT" -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=2 \
    -o ControlMaster=auto -o "ControlPath=${CTL}" -o ControlPersist=300 \
    "${USER_NAME}@${HOST_IP}" 'python3 -' <<'PY' 2>/dev/null || echo '{"ok":false}'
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
cpu_pct = max(0, min(100, round(((t2 - t1) - (i2 - i1)) * 100 / (t2 - t1)))) if (t2 - t1) > 0 else 0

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
PY
