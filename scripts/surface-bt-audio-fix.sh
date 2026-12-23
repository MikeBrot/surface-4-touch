#!/usr/bin/env bash
set -euo pipefail
mkdir -p ~/.config/pipewire/pipewire.conf.d ~/.config/pipewire/pipewire-pulse.conf.d ~/.config/wireplumber/wireplumber.conf.d ~/.config/systemd/user ~/.local/bin

cat > ~/.config/pipewire/pipewire.conf.d/51-surface-smooth-audio.conf << "CONF"
context.properties = {
  default.clock.quantum     = 2048
  default.clock.min-quantum = 1024
  default.clock.max-quantum = 4096
}
CONF

cat > ~/.config/pipewire/pipewire-pulse.conf.d/51-surface-pulse-buffer.conf << "CONF"
pulse.properties = {
  pulse.min.req     = 1024/48000
  pulse.default.req = 2048/48000
  pulse.min.frag    = 1024/48000
  pulse.min.quantum = 1024/48000
}
CONF

cat > ~/.config/wireplumber/wireplumber.conf.d/51-bluez-smooth.conf << "CONF"
monitor.bluez.rules = [
  {
    matches = [
      {
        node.name = "~bluez_output.*"
      }
    ]
    actions = {
      update-props = {
        node.latency = "2048/48000"
        session.suspend-timeout-seconds = 0
      }
    }
  }
]
CONF

BT_DEVS=$(bluetoothctl devices Connected 2>/dev/null | awk "{print \$2}" || true)
CUR_VOL=$(wpctl get-volume @DEFAULT_AUDIO_SINK@ 2>/dev/null | awk "{print \$2}" || echo "")

~/.local/bin/surface-audio-priority 2>/dev/null || true
systemctl --user daemon-reload
systemctl --user enable --now surface-audio-priority.timer 2>/dev/null || true
systemctl --user restart pipewire pipewire-pulse wireplumber
sleep 2

for mac in $BT_DEVS; do
  bluetoothctl connect "$mac" >/dev/null 2>&1 || true
done
sleep 2
if [ -n "$CUR_VOL" ]; then
  wpctl set-volume @DEFAULT_AUDIO_SINK@ "$CUR_VOL" 2>/dev/null || true
fi
echo "Bluetooth-Audio Puffer & Prioritaet aktiv!"
