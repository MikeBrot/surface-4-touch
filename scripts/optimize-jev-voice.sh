#!/usr/bin/env bash
# Optimiert jev-voice.service (Voicebind / Whisper) fuer das Microsoft Surface Pro 4:
# - Push-to-Talk (wake_enabled = false) statt dauerhafter Hintergrund-Transkription
# - Whisper auf 2 Threads (-t 2) & niedrige Prioritaet (nice -n 15) begrenzt
# - Systemd Drop-in (Nice=15, IOSchedulingClass=idle, CPUQuota=120%, MemoryHigh=350M)
# - Stoppt & deaktiviert jev-voice.service standardmaessig (Einschalten jederzeit per Widget/CLI)
set -euo pipefail

CFG="$HOME/.config/jev-voice/config.toml"
RUN_SH="$HOME/.config/omarchy/plugins/io.github.tenfingerseddy.voicebind/run.sh"
DROPIN_DIR="$HOME/.config/systemd/user/jev-voice.service.d"
DROPIN="$DROPIN_DIR/10-surface-optimize.conf"

if [[ -f "$CFG" ]]; then
  sed -i 's/^"wake_enabled" *= *true/"wake_enabled" = false/' "$CFG"
  sed -i 's/^"end_silence_ms" *= *360/"end_silence_ms" = 450/' "$CFG"
  echo "OK: $CFG auf Push-to-Talk (wake_enabled = false) optimiert."
fi

if [[ -f "$RUN_SH" ]]; then
  if grep -q 'whisper-server -m "\$vt_data/models/ggml-base.en.bin" -t 4' "$RUN_SH"; then
    sed -i 's|whisper-server -m "\$vt_data/models/ggml-base.en.bin" -t 4|vt_threads="\${VT_WHISPER_THREADS:-2}"\n  nice -n 15 whisper-server -m "\$vt_data/models/ggml-base.en.bin" -t "\$vt_threads"|' "$RUN_SH"
    echo "OK: $RUN_SH auf -t 2 + nice -n 15 optimiert."
  fi
fi

mkdir -p "$DROPIN_DIR"
cat > "$DROPIN" <<'EOF'
[Service]
# Surface Pro 4 optimization: keep Voicebind/Whisper responsive without saturating the system.
Nice=15
IOSchedulingClass=idle
CPUQuota=120%
MemoryHigh=350M
Environment=VT_WHISPER_THREADS=2
EOF

systemctl --user daemon-reload 2>/dev/null || true
systemctl --user disable --now jev-voice.service 2>/dev/null || true
pkill -x whisper-server 2>/dev/null || true
echo "OK: jev-voice.service gestoppt, deaktiviert und mit CPU/RAM-Limits versehen."
