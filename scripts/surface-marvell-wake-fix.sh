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
if [ "$1" = "post" ]; then
  iw dev wlp1s0 set power_save off 2>/dev/null || true
  rfkill block bluetooth 2>/dev/null || true
  sleep 1
  rfkill unblock bluetooth 2>/dev/null || true
  systemctl restart bluetooth 2>/dev/null || true
  for u in $(systemctl list-units --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do
    systemctl restart "$u" 2>/dev/null || true
  done
fi
HOOK
chmod +x /usr/lib/systemd/system-sleep/surface-resume.sh

echo "[4/4] Deaktiviere WLAN PowerSave sofort ..."
iw dev wlp1s0 set power_save off 2>/dev/null || true

echo "Fertig! Marvell WLAN/BT-Fix und Standby-Wake-Hook sind aktiv (Modprobe-Optionen greifen nach Neustart)."
