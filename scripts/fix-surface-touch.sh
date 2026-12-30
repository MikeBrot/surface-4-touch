#!/usr/bin/env bash
set -euo pipefail

# Surface Pro 4 Touchscreen All-in-One Repair, Settings Menu & Phone Status Monitor
# Runs on Omarchy / Arch Linux (Surface Pro 4).
# Usage:
#   ./fix-surface-touch.sh            -> interactive menu
#   ./fix-surface-touch.sh --auto     -> full repair + install monitor
#   ./fix-surface-touch.sh --settings -> settings menu

CONFIG_FILE="${HOME}/.config/surface-touch-menu.conf"
IPTSD_CONF="/etc/iptsd.conf"
MONITOR_BIN="/usr/local/bin/surface-touch-monitor"
MONITOR_UNIT="/etc/systemd/system/surface-touch-monitor.service"

# Default configurable settings
ENABLE_STYLUS="true"
DISABLE_ON_PALM="true"
DISABLE_ON_STYLUS="true"
TOUCH_ACTIVATION_THRESHOLD="24"
TOUCH_DEACTIVATION_THRESHOLD="20"
AUTO_UPDATE_BOOTLOADER="true"
AUTO_REBOOT_IF_NEEDED="false"
INSTALL_LIBWACOM="false"
MONITOR_PORT="8799"
ENABLE_PHONE_MONITOR="true"

load_config() {
  if [[ -f "$CONFIG_FILE" ]]; then
    # shellcheck disable=SC1090
    source "$CONFIG_FILE"
  fi
}

save_config() {
  mkdir -p "$(dirname "$CONFIG_FILE")"
  cat <<EOF > "$CONFIG_FILE"
ENABLE_STYLUS="${ENABLE_STYLUS}"
DISABLE_ON_PALM="${DISABLE_ON_PALM}"
DISABLE_ON_STYLUS="${DISABLE_ON_STYLUS}"
TOUCH_ACTIVATION_THRESHOLD="${TOUCH_ACTIVATION_THRESHOLD}"
TOUCH_DEACTIVATION_THRESHOLD="${TOUCH_DEACTIVATION_THRESHOLD}"
AUTO_UPDATE_BOOTLOADER="${AUTO_UPDATE_BOOTLOADER}"
AUTO_REBOOT_IF_NEEDED="${AUTO_REBOOT_IF_NEEDED}"
INSTALL_LIBWACOM="${INSTALL_LIBWACOM}"
MONITOR_PORT="${MONITOR_PORT}"
ENABLE_PHONE_MONITOR="${ENABLE_PHONE_MONITOR}"
EOF
  echo "Einstellungen gespeichert in ${CONFIG_FILE}."
}

need_root() {
  if [[ "${EUID}" -ne 0 ]]; then
    echo "Benoetige Root-Rechte (sudo)..."
    sudo -v
    SUDO="sudo"
  else
    SUDO=""
  fi
}

get_lan_ip() {
  ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="src") print $(i+1)}' | head -n1 || hostname -I 2>/dev/null | awk '{print $1}' || echo "127.0.0.1"
}

ensure_surface_repo() {
  if ! grep -q '^\[linux-surface\]' /etc/pacman.conf 2>/dev/null; then
    echo "--> Richte linux-surface Repository ein..."
    curl -fsSL https://raw.githubusercontent.com/linux-surface/linux-surface/master/pkg/keys/surface.asc \
      | ${SUDO} pacman-key --add -
    ${SUDO} pacman-key --finger 56C464BAAC421453
    ${SUDO} pacman-key --lsign-key 56C464BAAC421453
    printf '\n[linux-surface]\nServer = https://pkg.surfacelinux.com/arch/\n' \
      | ${SUDO} tee -a /etc/pacman.conf >/dev/null
  else
    echo "--> linux-surface Repository bereits vorhanden."
  fi
}

install_packages() {
  local pkgs=(linux-surface linux-surface-headers iptsd python)
  if [[ "${INSTALL_LIBWACOM}" == "true" ]]; then
    pkgs+=(libwacom-surface)
  fi
  echo "--> Installiere bzw. pruefe Pakete: ${pkgs[*]}"
  ${SUDO} env OMARCHY_ALLOW_DIRECT_PACMAN=1 pacman -Sy --needed --noconfirm "${pkgs[@]}"
}

update_bootloader() {
  if [[ "${AUTO_UPDATE_BOOTLOADER}" != "true" ]]; then
    echo "--> Bootloader-Update laut Einstellung uebersprungen."
    return 0
  fi
  if command -v limine-update >/dev/null 2>&1; then
    echo "--> Aktualisiere Limine Bootloader..."
    ${SUDO} limine-update || true
  elif command -v grub-mkconfig >/dev/null 2>&1 && [[ -d /boot/grub ]]; then
    echo "--> Aktualisiere GRUB Bootloader..."
    ${SUDO} grub-mkconfig -o /boot/grub/grub.cfg || true
  elif command -v bootctl >/dev/null 2>&1 && bootctl is-installed >/dev/null 2>&1; then
    echo "--> systemd-boot erkannt: bitte sicherstellen, dass linux-surface als Eintrag gewaehlt wird."
  else
    echo "--> Kein automatisches Bootloader-Tool erkannt."
  fi
}

apply_iptsd_config() {
  echo "--> Schreibe ${IPTSD_CONF} mit deinen Einstellungen..."
  if [[ -f "${IPTSD_CONF}" && ! -f "${IPTSD_CONF}.bak" ]]; then
    ${SUDO} cp "${IPTSD_CONF}" "${IPTSD_CONF}.bak"
  fi
  ${SUDO} tee "${IPTSD_CONF}" >/dev/null <<EOF
[Config]
InvertX = false
InvertY = false

[Touchscreen]
DisableOnPalm = ${DISABLE_ON_PALM}
DisableOnStylus = ${DISABLE_ON_STYLUS}

[Contacts]
ActivationThreshold = ${TOUCH_ACTIVATION_THRESHOLD}
DeactivationThreshold = ${TOUCH_DEACTIVATION_THRESHOLD}

[Stylus]
Disable = $( [[ "${ENABLE_STYLUS}" == "true" ]] && echo "false" || echo "true" )
EOF
}

install_phone_monitor() {
  echo "--> Richte lokalen Status-Monitor fuer das Handy (Port ${MONITOR_PORT}) ein..."
  ${SUDO} tee "${MONITOR_BIN}" >/dev/null <<'PYEOF'
#!/usr/bin/env python3
import http.server
import json
import os
import platform
import socket
import subprocess
import time

PORT = int(os.environ.get("SURFACE_MONITOR_PORT", "8799"))

def run_out(cmd):
    try:
        p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, timeout=3)
        return p.stdout.strip(), p.returncode
    except Exception:
        return "", 1

def find_touch_devices():
    devices = []
    try:
        with open("/proc/bus/input/devices", "r", errors="ignore") as f:
            for line in f:
                if line.startswith("N: Name="):
                    name = line.split("=", 1)[1].strip().strip('"')
                    low = name.lower()
                    if any(k in low for k in ("ipts", "touchscreen", "touch", "surface", "n-trig")):
                        devices.append(name)
    except Exception:
        pass
    return devices

def get_status():
    kernel = platform.release()
    is_surface = "surface" in kernel.lower()
    iptsd_units, _ = run_out(["systemctl", "list-units", "--type=service", "--state=active", "--no-legend", "iptsd*"])
    _, pg_rc = run_out(["pgrep", "-x", "iptsd"])
    iptsd_active = bool(iptsd_units.strip()) or (pg_rc == 0)
    iptsd_state = "active" if iptsd_active else "inactive"
    touch_devs = find_touch_devices()
    touch_ok = is_surface and iptsd_active and len(touch_devs) > 0
    return {
        "online": True,
        "hostname": socket.gethostname(),
        "kernel": kernel,
        "isSurfaceKernel": is_surface,
        "iptsdStatus": iptsd_state or "unknown",
        "iptsdActive": iptsd_active,
        "touchFound": len(touch_devs) > 0,
        "touchDevices": touch_devs[:6],
        "touchOk": touch_ok,
        "timestamp": int(time.time()),
    }

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path in ("/", "/status", "/health"):
            body = json.dumps(get_status(), ensure_ascii=False).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404)
            self.end_headers()

    def log_message(self, format, *args):
        return

if __name__ == "__main__":
    server = http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    server.serve_forever()
PYEOF
  ${SUDO} chmod +x "${MONITOR_BIN}"

  ${SUDO} tee "${MONITOR_UNIT}" >/dev/null <<EOF
[Unit]
Description=Surface Pro 4 Touch Status Monitor (read-only LAN JSON)
After=network-online.target

[Service]
Type=simple
Environment=SURFACE_MONITOR_PORT=${MONITOR_PORT}
ExecStart=/usr/bin/python3 ${MONITOR_BIN}
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF

  ${SUDO} systemctl daemon-reload
  ${SUDO} systemctl enable --now surface-touch-monitor.service
  if command -v ufw >/dev/null 2>&1; then
    echo "--> Gebe Port ${MONITOR_PORT} in der Firewall (ufw) frei..."
    ${SUDO} ufw allow "${MONITOR_PORT}/tcp" || true
  fi
  local lan_ip
  lan_ip="$(get_lan_ip)"
  echo "--> Status-Monitor laeuft! Im Handy-Widget diese IP eintragen: ${lan_ip} (Port ${MONITOR_PORT})"
}

stop_phone_monitor() {
  ${SUDO} systemctl disable --now surface-touch-monitor.service 2>/dev/null || true
  echo "--> Status-Monitor gestoppt."
}

restart_touch_service() {
  echo "--> Pruefe bzw. starte iptsd Dienste neu..."
  ${SUDO} udevadm control --reload-rules || true
  ${SUDO} udevadm trigger || true
  local units
  units="$(systemctl list-units --plain --type=service --all --no-legend 'iptsd*' | awk '{print $1}')"
  if [[ -n "${units}" ]]; then
    for u in ${units}; do
      ${SUDO} systemctl stop "${u}" 2>/dev/null || true
      ${SUDO} systemctl reset-failed "${u}" 2>/dev/null || true
    done
  fi
  ${SUDO} modprobe -r ipts 2>/dev/null || true
  sleep 1
  ${SUDO} modprobe ipts 2>/dev/null || true
  sleep 2
  if ! pgrep -x iptsd >/dev/null 2>&1; then
    local dev
    dev="$(iptsd-find-hidraw 2>/dev/null | head -n1 || true)"
    if [[ -n "${dev}" ]]; then
      ${SUDO} systemctl start "iptsd@$(systemd-escape --path "${dev}").service" || true
    else
      echo "--> Hinweis: iptsd@ wird automatisch per udev gestartet, sobald linux-surface gebootet ist."
    fi
  fi
  for u in $(systemctl list-units --plain --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do
    ${SUDO} systemctl --no-pager --lines=5 status "${u}" || true
  done
}

full_repair() {
  need_root
  echo "=== Starte komplette Surface Pro 4 Touchscreen-Reparatur ==="
  local kernel
  kernel="$(uname -r)"
  echo "Aktiver Kernel: ${kernel}"

  ensure_surface_repo
  install_packages
  apply_iptsd_config
  update_bootloader
  restart_touch_service
  if [[ "${ENABLE_PHONE_MONITOR}" == "true" ]]; then
    install_phone_monitor
  fi

  echo ""
  if [[ "${kernel}" != *surface* ]]; then
    echo "WICHTIG: Aktuell laeuft noch '${kernel}' statt linux-surface."
    if [[ "${AUTO_REBOOT_IF_NEEDED}" == "true" ]]; then
      echo "Starte in 5 Sekunden neu..."
      sleep 5
      ${SUDO} reboot
    else
      echo "Bitte jetzt neu starten und im Boot-Menue 'linux-surface' waehlen."
    fi
  else
    echo "Fertig! linux-surface und iptsd sind aktiv."
  fi
}

show_diagnostics() {
  echo "=== Diagnose Surface Pro 4 ==="
  echo "LAN-IP: $(get_lan_ip)"
  echo "Kernel: $(uname -r)"
  echo "Installierte Surface-Pakete:"
  pacman -Qs 'linux-surface|iptsd|libwacom-surface' 2>/dev/null || echo "  (keine gefunden)"
  echo ""
  echo "iptsd Dienst:"
  systemctl --no-pager --lines=6 status iptsd 2>/dev/null || echo "  (iptsd nicht aktiv)"
  echo ""
  echo "Handy-Status-Monitor:"
  systemctl --no-pager --lines=4 status surface-touch-monitor 2>/dev/null || echo "  (Monitor nicht aktiv)"
  echo ""
  echo "Kernel-Meldungen (IPTS / MEI / Surface):"
  dmesg 2>/dev/null | grep -iE 'ipts|mei_me|surface' | tail -n 12 || echo "  (dmesg benoetigt Root-Rechte)"
}

toggle_bool() {
  if [[ "$1" == "true" ]]; then echo "false"; else echo "true"; fi
}

settings_menu() {
  while true; do
    echo ""
    echo "=== Einstellungsmenue (Surface Pro 4 Touch) ==="
    echo "1) Handballenerkennung (DisableOnPalm):     ${DISABLE_ON_PALM}"
    echo "2) Touch aus bei Stift (DisableOnStylus):   ${DISABLE_ON_STYLUS}"
    echo "3) Surface-Stift aktiv (Stylus):            ${ENABLE_STYLUS}"
    echo "4) Touch-Empfindlichkeit (Aktiv/Deaktiv):   ${TOUCH_ACTIVATION_THRESHOLD} / ${TOUCH_DEACTIVATION_THRESHOLD}"
    echo "5) Bootloader automatisch aktualisieren:    ${AUTO_UPDATE_BOOTLOADER}"
    echo "6) Auto-Neustart bei Kernel-Wechsel:        ${AUTO_REBOOT_IF_NEEDED}"
    echo "7) Handy-Status-Monitor aktivieren:         ${ENABLE_PHONE_MONITOR} (Port ${MONITOR_PORT})"
    echo "8) Einstellungen speichern & anwenden"
    echo "9) Standardwerte wiederherstellen"
    echo "0) Zurueck zum Hauptmenue"
    read -rp "Auswahl: " choice

    case "$choice" in
      1) DISABLE_ON_PALM="$(toggle_bool "$DISABLE_ON_PALM")"; save_config ;;
      2) DISABLE_ON_STYLUS="$(toggle_bool "$DISABLE_ON_STYLUS")"; save_config ;;
      3) ENABLE_STYLUS="$(toggle_bool "$ENABLE_STYLUS")"; save_config ;;
      4)
        echo "Kleinere Werte = empfindlicher (Standard: 24 / 20)"
        read -rp "Aktivierungs-Schwelle [${TOUCH_ACTIVATION_THRESHOLD}]: " a
        read -rp "Deaktivierungs-Schwelle [${TOUCH_DEACTIVATION_THRESHOLD}]: " d
        [[ "${a:-}" =~ ^[0-9]+$ ]] && TOUCH_ACTIVATION_THRESHOLD="$a"
        [[ "${d:-}" =~ ^[0-9]+$ ]] && TOUCH_DEACTIVATION_THRESHOLD="$d"
        save_config
        ;;
      5) AUTO_UPDATE_BOOTLOADER="$(toggle_bool "$AUTO_UPDATE_BOOTLOADER")"; save_config ;;
      6) AUTO_REBOOT_IF_NEEDED="$(toggle_bool "$AUTO_REBOOT_IF_NEEDED")"; save_config ;;
      7)
        ENABLE_PHONE_MONITOR="$(toggle_bool "$ENABLE_PHONE_MONITOR")"
        read -rp "Monitor-Port [${MONITOR_PORT}]: " p
        [[ "${p:-}" =~ ^[0-9]+$ ]] && MONITOR_PORT="$p"
        save_config
        ;;
      8)
        save_config
        need_root
        apply_iptsd_config
        restart_touch_service
        if [[ "${ENABLE_PHONE_MONITOR}" == "true" ]]; then
          install_phone_monitor
        else
          stop_phone_monitor
        fi
        ;;
      9)
        ENABLE_STYLUS="true"
        DISABLE_ON_PALM="true"
        DISABLE_ON_STYLUS="true"
        TOUCH_ACTIVATION_THRESHOLD="24"
        TOUCH_DEACTIVATION_THRESHOLD="20"
        AUTO_UPDATE_BOOTLOADER="true"
        AUTO_REBOOT_IF_NEEDED="false"
        INSTALL_LIBWACOM="false"
        MONITOR_PORT="8799"
        ENABLE_PHONE_MONITOR="true"
        save_config
        echo "Standardwerte wiederhergestellt."
        ;;
      0) break ;;
      *) echo "Ungueltige Auswahl." ;;
    esac
  done
}

main_menu() {
  while true; do
    echo ""
    echo "=============================================="
    echo "  Surface Pro 4 Touchscreen Tool (Omarchy)"
    echo "  Kernel: $(uname -r) | IP: $(get_lan_ip)"
    echo "=============================================="
    echo "1) Alles automatisch reparieren (Kernel, iptsd, Bootloader, Monitor)"
    echo "2) Nur Touch-Dienst (iptsd) neu starten"
    echo "3) Handy-Status-Monitor starten / aktualisieren"
    echo "4) Diagnose & Status anzeigen"
    echo "5) Einstellungsmenue oeffnen"
    echo "0) Beenden"
    read -rp "Auswahl: " choice

    case "$choice" in
      1) full_repair ;;
      2) need_root; restart_touch_service ;;
      3) need_root; install_phone_monitor ;;
      4) show_diagnostics ;;
      5) settings_menu ;;
      0) echo "Tschuess!"; exit 0 ;;
      *) echo "Ungueltige Auswahl." ;;
    esac
  done
}

load_config

if [[ "${1:-}" == "--auto" ]]; then
  full_repair
elif [[ "${1:-}" == "--settings" ]]; then
  settings_menu
else
  main_menu
fi
