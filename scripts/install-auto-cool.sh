#!/usr/bin/env bash
# Installs/updates /usr/local/bin/surface-auto-cool + systemd service on Surface
# Usage: sudo bash install-auto-cool.sh <enabled:true|false> <hot_temp_c> [normal_profile] [auto_gov:true|false]
set -euo pipefail

ENABLED="${1:-true}"
HOT_TEMP="${2:-75}"
NORMAL_PROFILE="${3:-balanced}"
AUTO_GOV="${4:-false}"
COOL_TEMP=$(( HOT_TEMP - 10 ))
(( COOL_TEMP < 45 )) && COOL_TEMP=45

cat <<EOF > /etc/surface-auto-cool.conf
ENABLED=${ENABLED}
HOT_TEMP=${HOT_TEMP}
COOL_TEMP=${COOL_TEMP}
NORMAL_PROFILE=${NORMAL_PROFILE}
AUTO_GOV=${AUTO_GOV}
EOF

cat <<'PYEOF' > /usr/local/bin/surface-auto-cool
#!/usr/bin/env python3
import glob
import os
import subprocess
import time

CONF = "/etc/surface-auto-cool.conf"

def read_conf():
    cfg = {
        "ENABLED": "true",
        "HOT_TEMP": "75",
        "COOL_TEMP": "65",
        "NORMAL_PROFILE": "balanced",
        "AUTO_GOV": "false",
    }
    try:
        with open(CONF) as f:
            for line in f:
                if "=" in line:
                    k, v = line.strip().split("=", 1)
                    cfg[k.strip()] = v.strip()
    except Exception:
        pass
    return cfg

def read_file(path, default=""):
    try:
        with open(path) as f:
            return f.read().strip()
    except Exception:
        return default

def write_file(path, val):
    try:
        with open(path, "w") as f:
            f.write(val)
    except Exception:
        pass

def read_temp():
    for z in sorted(os.listdir("/sys/class/thermal")) if os.path.isdir("/sys/class/thermal") else []:
        zp = os.path.join("/sys/class/thermal", z)
        if read_file(os.path.join(zp, "type")) == "x86_pkg_temp":
            try:
                return int(read_file(os.path.join(zp, "temp"), "0")) // 1000
            except Exception:
                pass
    return 0

def set_gov_epp(gov, epp):
    for p in glob.glob("/sys/devices/system/cpu/cpu*/cpufreq/scaling_governor"):
        write_file(p, gov)
    for p in glob.glob("/sys/devices/system/cpu/cpu*/cpufreq/energy_performance_preference"):
        write_file(p, epp)

def set_mode(profile, no_turbo, gov=None, epp=None):
    subprocess.run(["powerprofilesctl", "set", profile], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    write_file("/sys/devices/system/cpu/intel_pstate/no_turbo", "1" if no_turbo else "0")
    if gov and epp:
        set_gov_epp(gov, epp)

throttled = False
last_gov_state = ""

while True:
    cfg = read_conf()
    hot = int(cfg.get("HOT_TEMP", "75"))
    cool = int(cfg.get("COOL_TEMP", str(hot - 10)))
    normal = cfg.get("NORMAL_PROFILE", "balanced")
    auto_cool = cfg.get("ENABLED") == "true"
    auto_gov = cfg.get("AUTO_GOV") == "true"

    t = read_temp()
    if auto_cool:
        if not throttled and t >= hot:
            set_mode("power-saver", True, "powersave" if auto_gov else None, "power" if auto_gov else None)
            throttled = True
            last_gov_state = "hot"
        elif throttled and t > 0 and t <= cool:
            set_mode(normal, False)
            throttled = False
            last_gov_state = ""
    else:
        throttled = False

    if auto_gov and not throttled:
        ac = read_file("/sys/class/power_supply/ADP1/online", "0") == "1"
        try:
            bat = int(read_file("/sys/class/power_supply/BAT1/capacity", "100"))
        except Exception:
            bat = 100
        try:
            load1 = os.getloadavg()[0]
        except Exception:
            load1 = 0.0

        if not ac:
            if bat < 25:
                st = "bat_low"
                if st != last_gov_state:
                    set_gov_epp("powersave", "power")
                    write_file("/sys/devices/system/cpu/intel_pstate/no_turbo", "1")
                    last_gov_state = st
            elif load1 > 2.2 and t < cool:
                st = "bat_boost"
                if st != last_gov_state:
                    set_gov_epp("powersave", "balance_performance")
                    write_file("/sys/devices/system/cpu/intel_pstate/no_turbo", "0")
                    last_gov_state = st
            else:
                st = "bat_save"
                if st != last_gov_state:
                    set_gov_epp("powersave", "balance_power")
                    write_file("/sys/devices/system/cpu/intel_pstate/no_turbo", "1")
                    last_gov_state = st
        else:
            if load1 > 1.8 and t < max(cool, hot - 5):
                st = "ac_perf"
                if st != last_gov_state:
                    set_gov_epp("performance", "balance_performance")
                    write_file("/sys/devices/system/cpu/intel_pstate/no_turbo", "0")
                    last_gov_state = st
            else:
                st = "ac_idle"
                if st != last_gov_state:
                    set_gov_epp("powersave", "balance_power")
                    write_file("/sys/devices/system/cpu/intel_pstate/no_turbo", "0")
                    last_gov_state = st

    time.sleep(5)
PYEOF
chmod +x /usr/local/bin/surface-auto-cool

cat <<'UNITEOF' > /etc/systemd/system/surface-auto-cool.service
[Unit]
Description=Surface Automatic Temperature & CPU Governor Switcher
After=power-profiles-daemon.service

[Service]
Type=simple
ExecStart=/usr/local/bin/surface-auto-cool
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
UNITEOF

systemctl daemon-reload
if [ "$ENABLED" = "true" ] || [ "$AUTO_GOV" = "true" ]; then
  systemctl enable --now surface-auto-cool.service
  systemctl restart surface-auto-cool.service
  echo "Auto-Kuehlung (${ENABLED}, ab ${HOT_TEMP} C) & Auto-Governor (${AUTO_GOV}) aktiv!"
else
  systemctl disable --now surface-auto-cool.service 2>/dev/null || true
  echo "Auto-Kuehlung & Auto-Governor deaktiviert."
fi
