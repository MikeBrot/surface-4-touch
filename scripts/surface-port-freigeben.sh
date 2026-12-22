#!/usr/bin/env bash
set -euo pipefail

if [[ "${EUID}" -ne 0 ]]; then
  exec sudo -E bash "$0" "$@"
fi

PORT="${1:-8799}"

if command -v ufw >/dev/null 2>&1; then
  ufw allow "${PORT}/tcp"
  ufw status | grep -E "Status|${PORT}" || true
else
  echo "ufw ist nicht installiert."
fi

systemctl restart surface-touch-monitor.service 2>/dev/null || true
echo "Fertig! Port ${PORT} ist freigegeben."
