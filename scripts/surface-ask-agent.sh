#!/usr/bin/env bash
set -u
USER_NAME="${1:-oparchy}"
HOST_IP="${2:-192.168.178.99}"
AGENT="${3:-agy}"
shift 3 || true
PROMPT="$*"

case "$AGENT" in
  agy)
    if [[ -n "$PROMPT" ]]; then
      CMD="agy $(printf '%q' "$PROMPT")"
    else
      CMD="agy"
    fi
    ;;
  claude)
    if [[ -n "$PROMPT" ]]; then
      CMD="claude $(printf '%q' "$PROMPT")"
    else
      CMD="claude"
    fi
    ;;
  opencode)
    if [[ -n "$PROMPT" ]]; then
      CMD="opencode --prompt $(printf '%q' "$PROMPT")"
    else
      CMD="opencode"
    fi
    ;;
  *)
    CMD="agy"
    ;;
esac

SSH_PORT=22
[[ "$HOST_IP" == "127.0.0.1" ]] && SSH_PORT=2222
ssh -t -p "$SSH_PORT" -i /root/.ssh/surface_ed25519 -o StrictHostKeyChecking=accept-new "${USER_NAME}@${HOST_IP}" \
  "export PATH=\$HOME/.local/state/omarchy/agent-accounts/bin:\$HOME/.local/share/mise/shims:\$HOME/.local/bin:\$PATH; ${CMD}"
echo ""
read -rp "Enter zum Schliessen..."
