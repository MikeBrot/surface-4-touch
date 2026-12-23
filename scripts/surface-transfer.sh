#!/usr/bin/env bash
# Transfer files between phone and Surface Pro 4 via SCP/SSH
# Usage:
#   surface-transfer get <user> <host> <remote_path>
#   surface-transfer put <user> <host> <remote_dir>
set -euo pipefail

MODE="${1:-}"
USER_NAME="${2:-oparchy}"
HOST_IP="${3:-192.168.178.99}"
TARGET="${4:-/home/oparchy}"
KEY="/root/.ssh/surface_ed25519"
SSH_PORT=22
[[ "$HOST_IP" == "127.0.0.1" ]] && SSH_PORT=2222
CTL="/tmp/surface-ctl-${USER_NAME}@${HOST_IP}-${SSH_PORT}"
SSH_OPTS=(-i "$KEY" -P "$SSH_PORT" -o StrictHostKeyChecking=accept-new -o ConnectTimeout=5 -o ControlMaster=auto -o "ControlPath=${CTL}" -o ControlPersist=300)

if [[ "$MODE" == "get" ]]; then
  DEST="/sdcard/Download/Surface"
  mkdir -p "$DEST"
  BASE="$(basename "$TARGET")"
  scp "${SSH_OPTS[@]}" "${USER_NAME}@${HOST_IP}:${TARGET}" "${DEST}/${BASE}" >/dev/null 2>&1
  echo "Gespeichert in Downloads/Surface/${BASE}"
elif [[ "$MODE" == "put" ]]; then
  TMP_PICK="/tmp/surface-pick-upload"
  rm -rf "$TMP_PICK" && mkdir -p "$TMP_PICK"
  PICKED="$(omalauncher pick "$TMP_PICK" 2>/dev/null || true)"
  if [[ -z "$PICKED" ]]; then
    echo "Upload abgebrochen"
    exit 0
  fi
  COUNT=0
  while IFS= read -r f; do
    [[ -f "$f" ]] || continue
    scp "${SSH_OPTS[@]}" "$f" "${USER_NAME}@${HOST_IP}:${TARGET}/" >/dev/null 2>&1
    COUNT=$((COUNT + 1))
  done <<< "$PICKED"
  rm -rf "$TMP_PICK"
  echo "${COUNT} Datei(en) nach ${TARGET} gesendet"
fi
