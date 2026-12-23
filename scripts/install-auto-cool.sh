#!/usr/bin/env bash
# Installs/updates /usr/local/bin/surface-auto-cool + systemd service on Surface Pro 4
# Usage: sudo bash install-auto-cool.sh <enabled:true|false> <hot_temp_c> [normal_profile]
set -euo pipefail

ENABLED="${1:-true}"
HOT_TEMP="${2:-75}"
NORMAL_PROFILE="${3:-balanced}"
COOL_TEMP=$(( HOT_TEMP - 10 ))
(( COOL_TEMP < 45 )) && COOL_TEMP=45

cat <<EOF > /etc/surface-auto-cool.conf
ENABLED=${ENABLED}
HOT_TEMP=${HOT_TEMP}
COOL_TEMP=${COOL_TEMP}
NORMAL_PROFILE=${NORMAL_PROFILE}
EOF

cat <<'PYEOF' > /usr/local/bin/surface-auto-cool
#!/usr/bin/env python3
import os
import subprocess
import time

CONF = "/etc/surface-auto-cool.conf"

def read_conf():
    cfg = {"ENABLED": "true", "HOT_TEMP": "75", "COOL_TEMP": "65", "NORMAL_PROFILE": "balanced"}
    try:
        with open(CONF) as f:
            for line in f:
                if "=" in line:
                    k, v = line.strip().split("=", 1)
                    cfg[k.strip()] = v.strip()
    except Exception:
        pass
    return cfg

def read_temp():
    for z in sorted(os.listdir("/sys/class/thermal")) if os.path.isdir("/sys/class/thermal") else []:
        zp = os.path.join("/sys/class/thermal", z)
        try:
            if open(os.path.join(zp, "type")).read().strip() == "x86_pkg_temp":
                return int(open(os.path.join(zp, "temp")).read().strip()) // 1000
        except Exception:
            pass
    return 0

def set_mode(profile, no_turbo):
    subprocess.run(["powerprofilesctl", "set", profile], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        with open("/sys/devices/system/cpu/intel_pstate/no_turbo", "w") as f:
            f.write("1" if no_turbo else "0")
    except Exception:
        pass

throttled = False
while True:
    cfg = read_conf()
    if cfg.get("ENABLED") == "true":
        hot = int(cfg.get("HOT_TEMP", "75"))
        cool = int(cfg.get("COOL_TEMP", str(hot - 10)))
        normal = cfg.get("NORMAL_PROFILE", "balanced")
        t = read_temp()
        if not throttled and t >= hot:
            set_mode("power-saver", True)
            throttled = True
        elif throttled and t > 0 and t <= cool:
            set_mode(normal, False)
            throttled = False
    else:
        throttled = False
    time.sleep(5)
PYEOF
chmod +x /usr/local/bin/surface-auto-cool

cat <<'UNITEOF' > /etc/systemd/system/surface-auto-cool.service
[Unit]
Description=Surface Pro 4 Automatic Temperature Power-Profile Switcher
After=power-profiles-daemon.service

[Service]
Type=simple
ExecStart=/usr/bin/python3 /usr/local/bin/surface-auto-cool
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
UNITEOF

systemctl daemon-reload
if [[ "${ENABLED}" == "true" ]]; then
  systemctl enable --now surface-auto-cool.service
  systemctl restart surface-auto-cool.service
  echo "Auto-Kuehlung aktiv: ab ${HOT_TEMP} C -> power-saver (Turbo aus), unter ${COOL_TEMP} C -> ${NORMAL_PROFILE}"
else
  systemctl disable --now surface-auto-cool.service 2>/dev/null || true
  echo "Auto-Kuehlung deaktiviert."
fi
