#!/usr/bin/env bash
TARGET="user@192.168.1.100"
if [[ -f /tmp/surface-target ]]; then
  t="$(head -n1 /tmp/surface-target | tr -d '\r\n')"
  [[ -n "$t" ]] && TARGET="$t"
fi
echo "Verbinde mit ${TARGET}..."
ssh -i /root/.ssh/surface_ed25519 -o StrictHostKeyChecking=accept-new "${TARGET}"
echo ""
echo "SSH-Verbindung beendet. Lokale Shell:"
exec bash
