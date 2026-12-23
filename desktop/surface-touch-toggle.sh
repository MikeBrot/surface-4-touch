#!/usr/bin/env bash
set -u
PIDS="$(ps -eo pid,comm,args | awk '$2=="python3" && /surface-touch-widget/ {print $1}')"
if [[ -n "$PIDS" ]]; then
  for p in $PIDS; do
    kill "$p" 2>/dev/null || true
  done
else
  setsid nohup "$HOME/.local/bin/surface-touch-widget" >/tmp/surface-widget.log 2>&1 </dev/null &
fi
