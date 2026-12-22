#!/usr/bin/env bash
set -euo pipefail

# Richtet lokalen SSH-Zugang (Port 22 im WLAN) auf einem Surface Pro 4 mit Omarchy / Arch Linux ein.
# Verwendung: bash surface-ssh-einrichten.sh "ssh-ed25519 AAAA... dein-key"

PUBKEY="${1:-}"
TARGET_USER="${SUDO_USER:-${USER}}"
TARGET_HOME="$(getent passwd "${TARGET_USER}" | cut -d: -f6)"

if [[ -z "${PUBKEY}" ]]; then
  read -rp "Oeffentlichen SSH-Schluessel einfuegen (oder leer lassen fuer Passwort-Login): " PUBKEY
fi

if [[ "${EUID}" -ne 0 ]]; then
  exec sudo -E bash "$0" "${PUBKEY}"
fi

echo "=== SSH-Zugang fuer Surface Pro 4 einrichten ==="
echo "Benutzer: ${TARGET_USER} (${TARGET_HOME})"

if ! command -v sshd >/dev/null 2>&1; then
  echo "--> Installiere openssh..."
  pacman -Sy --needed --noconfirm openssh
fi

if [[ -n "${PUBKEY}" ]]; then
  SSH_DIR="${TARGET_HOME}/.ssh"
  AUTH_FILE="${SSH_DIR}/authorized_keys"
  mkdir -p "${SSH_DIR}"
  touch "${AUTH_FILE}"
  if ! grep -qxF "${PUBKEY}" "${AUTH_FILE}"; then
    echo "${PUBKEY}" >> "${AUTH_FILE}"
    echo "--> Oeffentlicher Schluessel hinzugefuegt."
  else
    echo "--> Oeffentlicher Schluessel war bereits eingetragen."
  fi
  chown -R "${TARGET_USER}:${TARGET_USER}" "${SSH_DIR}"
  chmod 700 "${SSH_DIR}"
  chmod 600 "${AUTH_FILE}"
fi

echo "--> Aktiviere und starte sshd..."
systemctl enable --now sshd

if command -v ufw >/dev/null 2>&1; then
  echo "--> Oeffne Port 22 im lokalen Netzwerk (ufw)..."
  ufw allow from 192.168.0.0/16 to any port 22 proto tcp || ufw allow 22/tcp || true
fi

LAN_IP="$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="src") print $(i+1)}' | head -n1 || echo "unbekannt")"
echo ""
echo "=== FERTIG! ==="
echo "SSH laeuft fuer Benutzer '${TARGET_USER}' auf ${LAN_IP}:22"
