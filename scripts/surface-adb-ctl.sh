#!/usr/bin/env bash
# Probe ADB reverse tunnel on localhost or run adb pair / adb connect on the Surface Pro 4.
# Usage:
#   surface-adb-ctl probe
#   surface-adb-ctl pair <user> <host> <ip:port> <code>
#   surface-adb-ctl connect <user> <host> <ip:port>
set -euo pipefail

ACTION="${1:-probe}"
KEY="/root/.ssh/surface_ed25519"

if [[ "$ACTION" == "probe" ]]; then
  if curl -sf --max-time 1.2 http://127.0.0.1:8799/status >/dev/null 2>&1; then
    echo "127.0.0.1"
  else
    echo "NO_ADB_TUNNEL"
  fi
  exit 0
fi

USER_NAME="${2:-oparchy}"
HOST_IP="${3:-192.168.178.99}"
TARGET_ADDR="${4:-}"
PAIR_CODE="${5:-}"
SSH_PORT=22
[[ "$HOST_IP" == "127.0.0.1" ]] && SSH_PORT=2222
CTL="/tmp/surface-ctl-${USER_NAME}@${HOST_IP}-${SSH_PORT}"
SSH_OPTS=(-i "$KEY" -p "$SSH_PORT" -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=4 -o ControlMaster=auto -o "ControlPath=${CTL}" -o ControlPersist=300)

if [[ "$ACTION" == "pair" ]]; then
  if [[ -z "$TARGET_ADDR" || -z "$PAIR_CODE" ]]; then
    echo "Bitte IP:Port und 6-stelligen Pairing-Code eingeben"
    exit 0
  fi
  OUT=$(ssh "${SSH_OPTS[@]}" "${USER_NAME}@${HOST_IP}" "adb pair $(printf '%q' "$TARGET_ADDR") $(printf '%q' "$PAIR_CODE") 2>&1; ~/.local/bin/surface-adb-bridge 2>/dev/null || true" 2>&1 || true)
  echo "$OUT" | tail -n 2 | tr '\n' ' '
elif [[ "$ACTION" == "connect" ]]; then
  if [[ -z "$TARGET_ADDR" ]]; then
    echo "Bitte IP:Port für ADB Connect eingeben"
    exit 0
  fi
  OUT=$(ssh "${SSH_OPTS[@]}" "${USER_NAME}@${HOST_IP}" "adb connect $(printf '%q' "$TARGET_ADDR") 2>&1; ~/.local/bin/surface-adb-bridge 2>/dev/null || true" 2>&1 || true)
  echo "$OUT" | tail -n 2 | tr '\n' ' '
fi
