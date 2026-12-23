#!/usr/bin/env bash
TARGET="oparchy@192.168.178.99"
if [[ -f /tmp/surface-target ]]; then
  t="$(head -n1 /tmp/surface-target | tr -d '\r\n')"
  [[ -n "$t" ]] && TARGET="$t"
fi
echo "Verbinde mit ${TARGET}..."
SSH_PORT=22
[[ "$TARGET" == *"@127.0.0.1" ]] && SSH_PORT=2222
ssh -p "$SSH_PORT" -i /root/.ssh/surface_ed25519 -o StrictHostKeyChecking=accept-new "${TARGET}"
echo ""
echo "SSH-Verbindung beendet. Lokale Shell:"
exec bash
