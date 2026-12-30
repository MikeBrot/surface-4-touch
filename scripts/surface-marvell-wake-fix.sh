#!/usr/bin/env bash
# Installiert den dauerhaften Marvell WLAN/BT-Fix & Standby-Wake-Hook fuer das Surface Pro 4.
set -euo pipefail

if [[ "${EUID:-$(id -u)}" -ne 0 ]]; then
  echo "Bitte mit sudo ausfuehren: sudo bash $0"
  exit 1
fi

echo "[1/4] Schreibe /etc/modprobe.d/surface-marvell.conf ..."
cat > /etc/modprobe.d/surface-marvell.conf <<'CONF'
options mwifiex disable_auto_ds=1
options btusb enable_autosuspend=n
CONF

echo "[2/4] Schreibe /etc/NetworkManager/conf.d/90-surface-marvell.conf ..."
mkdir -p /etc/NetworkManager/conf.d
cat > /etc/NetworkManager/conf.d/90-surface-marvell.conf <<'CONF'
[device]
wifi.scan-rand-mac-address=no
CONF

echo "[3/4] Installiere Standby-Wake-Hook (/usr/lib/systemd/system-sleep/surface-resume.sh) ..."
mkdir -p /usr/lib/systemd/system-sleep
cat > /usr/lib/systemd/system-sleep/surface-resume.sh <<'HOOK'
#!/bin/sh
case "$1" in
  post)
    iw dev wlp1s0 set power_save off 2>/dev/null || true
    rfkill block bluetooth 2>/dev/null || true
    sleep 1
    rfkill unblock bluetooth 2>/dev/null || true
    systemctl restart bluetooth 2>/dev/null || true
    systemctl stop surface-touch-resume-check.service 2>/dev/null || true
    systemctl reset-failed surface-touch-resume-check.service 2>/dev/null || true
    systemd-run --no-block --collect --unit=surface-touch-resume-check /bin/sh -c '
      sleep 4
      if pgrep -x iptsd >/dev/null 2>&1 && systemctl list-units --plain --type=service --state=active --no-legend "iptsd*" | grep -q .; then
        exit 0
      fi
      for u in $(systemctl list-units --plain --type=service --all --no-legend "iptsd*" | awk "{print \$1}"); do
        systemctl stop "$u" 2>/dev/null || true
        systemctl reset-failed "$u" 2>/dev/null || true
      done
      modprobe -r ipts 2>/dev/null || true
      sleep 1
      modprobe ipts 2>/dev/null || true
      sleep 2
      if ! pgrep -x iptsd >/dev/null 2>&1; then
        dev=$(iptsd-find-hidraw 2>/dev/null | head -n1)
        if [ -n "$dev" ]; then
          systemctl start "iptsd@$(systemd-escape --path "$dev").service" 2>/dev/null || true
        fi
      fi
    ' >/dev/null 2>&1 || true
    ;;
esac
HOOK
chmod +x /usr/lib/systemd/system-sleep/surface-resume.sh

echo "[4/4] Deaktiviere WLAN PowerSave sofort ..."
iw dev wlp1s0 set power_save off 2>/dev/null || true

echo "Fertig! Marvell WLAN/BT-Fix und Standby-Wake-Hook sind aktiv (Modprobe-Optionen greifen nach Neustart)."
