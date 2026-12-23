#!/usr/bin/env bash
set -euo pipefail
CONF="/etc/default/limine"
ORDER="BOOT_ORDER=\"linux-surface, linux-surface-*, linux-omarchy, linux-omarchy-*, *, *fallback, Snapshots\""
if grep -q "^BOOT_ORDER=" "$CONF" 2>/dev/null; then
  sed -i "s|^BOOT_ORDER=.*|$ORDER|" "$CONF"
else
  printf "\n# Surface Pro 4: Linux-Surface als Standard, Omarchy-Standard als Auswahl\n%s\n" "$ORDER" >> "$CONF"
fi
limine-update
if [ -f /boot/limine.conf ]; then
  if grep -q "^timeout:[[:space:]]*0" /boot/limine.conf; then
    sed -i "s/^timeout:[[:space:]]*0/timeout: 3/" /boot/limine.conf
  fi
  echo "--- Neue Limine-Eintraege ---"
  grep -E "^(timeout:|/|\+)" /boot/limine.conf | head -n 15
fi
echo ""
echo "Fertig! Linux-Surface startet jetzt automatisch (Standard-Kernel bleibt im Boot-Menue)."
