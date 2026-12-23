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
import json, os, subprocess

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
