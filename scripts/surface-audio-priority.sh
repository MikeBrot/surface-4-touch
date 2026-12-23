#!/usr/bin/env bash
for pid in $(pgrep -f "stt_server\.py|whisper-server|mic-spectrum\.py" 2>/dev/null); do
  renice -n 15 -p "$pid" >/dev/null 2>&1 || true
  ionice -c 3 -p "$pid" >/dev/null 2>&1 || true
done
