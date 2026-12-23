#!/usr/bin/env bash
# Runs Omarchy desktop actions or captures a live Surface preview over multiplexed SSH.
# Usage: surface-omarchy-action <user> <host> <action>
set -euo pipefail

USER_NAME="${1:-oparchy}"
HOST_IP="${2:-192.168.178.99}"
ACT="${3:-menu}"
ARG="${4:-root}"
KEY="/root/.ssh/surface_ed25519"
SSH_PORT=22
[[ "$HOST_IP" == "127.0.0.1" ]] && SSH_PORT=2222
CTL="/tmp/surface-ctl-${USER_NAME}@${HOST_IP}-${SSH_PORT}"
SSH_OPTS=(-i "$KEY" -p "$SSH_PORT" -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=3 -o ControlMaster=auto -o "ControlPath=${CTL}" -o ControlPersist=300)

ENV_PREFIX='export XDG_RUNTIME_DIR=/run/user/$(id -u); export WAYLAND_DISPLAY=$(ls /run/user/$(id -u)/wayland-* 2>/dev/null | grep -v lock | head -n1 | xargs -r basename); [ -z "$WAYLAND_DISPLAY" ] && export WAYLAND_DISPLAY=wayland-1; export DISPLAY=:0; export HYPRLAND_INSTANCE_SIGNATURE=$(ls /run/user/$(id -u)/hypr/ 2>/dev/null | head -n1); export OMARCHY_PATH="$HOME/omarchy"; export PATH="$OMARCHY_PATH/bin:$HOME/.local/bin:$PATH";'

if [[ "$ACT" == "shot" ]]; then
  OUT="/tmp/surface-shot-$(date +%s).png"
  rm -f /tmp/surface-shot-*.png 2>/dev/null || true
  ssh "${SSH_OPTS[@]}" "${USER_NAME}@${HOST_IP}" "${ENV_PREFIX} grim -s 0.35 -t png -" > "$OUT"
  if [[ -s "$OUT" ]]; then
    echo "$OUT"
  else
    rm -f "$OUT"
    echo ""
  fi
  exit 0
fi

SAFE_ARG=$(printf '%s' "$ARG" | tr -cd 'a-zA-Z0-9._-')
[ -z "$SAFE_ARG" ] && SAFE_ARG="root"

case "$ACT" in
  menu)       CMD='omarchy-shell shell toggle omarchy.menu '\''{"menu":"root"}'\'' >/dev/null 2>&1 &' ;;
  summon)     CMD="omarchy-shell shell summon omarchy.menu '{\"menu\":\"${SAFE_ARG}\"}' >/dev/null 2>&1 &" ;;
  hide)       CMD='omarchy-shell shell hide omarchy.menu >/dev/null 2>&1 &' ;;
  apps)       CMD='setsid nohup omarchy-shell ipc omarchy.dock.apps >/dev/null 2>&1 </dev/null &' ;;
  themes)     CMD='setsid nohup omarchy-shell shell toggle omarchy.menu '\''{"menu":"theme"}'\'' >/dev/null 2>&1 </dev/null &' ;;
  wallpaper)  CMD='setsid nohup omarchy-shell shell toggle omarchy.menu '\''{"menu":"background"}'\'' >/dev/null 2>&1 </dev/null &' ;;
  terminal)   CMD='setsid nohup xdg-terminal-exec >/dev/null 2>&1 </dev/null &' ;;
  browser)    CMD='setsid nohup omarchy-launch-browser >/dev/null 2>&1 </dev/null &' ;;
  files)      CMD='setsid nohup omarchy-launch-files >/dev/null 2>&1 </dev/null &' ;;
  ws_prev)    CMD='hyprctl dispatch workspace e-1 >/dev/null' ;;
  ws_next)    CMD='hyprctl dispatch workspace e+1 >/dev/null' ;;
  fullscreen) CMD='hyprctl dispatch fullscreen 1 >/dev/null' ;;
  close)      CMD='hyprctl dispatch killactive >/dev/null' ;;
  vol_down)   CMD='wpctl set-volume @DEFAULT_AUDIO_SINK@ 5%- >/dev/null' ;;
  vol_up)     CMD='wpctl set-volume -l 1.5 @DEFAULT_AUDIO_SINK@ 5%+ >/dev/null' ;;
  vol_mute)   CMD='wpctl set-mute @DEFAULT_AUDIO_SINK@ toggle >/dev/null' ;;
  bright_dn)  CMD='brightnessctl set 10%- >/dev/null' ;;
  bright_up)  CMD='brightnessctl set 10%+ >/dev/null' ;;
  lock)       CMD='setsid nohup omarchy-lock-screen >/dev/null 2>&1 </dev/null &' ;;
  *)          exit 1 ;;
esac

ssh "${SSH_OPTS[@]}" "${USER_NAME}@${HOST_IP}" "${ENV_PREFIX} ${CMD}" >/dev/null 2>&1
echo "OK:${ACT}"
