#!/usr/bin/env bash
# All-in-One Installer fuer das Microsoft Surface Pro 4 unter Omarchy / Arch Linux
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

install_user_tools() {
  echo "==> Installiere Surface Desktop-Widget, Skripte & Systemd-User-Dienste ..."
  mkdir -p "$HOME/.local/bin" \
           "$HOME/.local/share/applications" \
           "$HOME/.config/systemd/user"

  install -m 755 "$REPO_DIR/desktop/surface-touch-widget.py" "$HOME/.local/bin/surface-touch-widget"
  install -m 755 "$REPO_DIR/desktop/surface-touch-toggle.sh" "$HOME/.local/bin/surface-touch-toggle"
  install -m 755 "$REPO_DIR/desktop/surface-input-daemon.py" "$HOME/.local/bin/surface-input-daemon"
  install -m 755 "$REPO_DIR/scripts/install-auto-cool.sh" "$HOME/.local/bin/install-auto-cool.sh"
  install -m 755 "$REPO_DIR/scripts/surface-boot-default.sh" "$HOME/.local/bin/surface-boot-default"
  install -m 755 "$REPO_DIR/scripts/surface-bt-audio-fix.sh" "$HOME/.local/bin/surface-bt-audio-fix"
  install -m 755 "$REPO_DIR/scripts/surface-audio-priority.sh" "$HOME/.local/bin/surface-audio-priority"
  install -m 755 "$REPO_DIR/scripts/surface-adb-bridge.sh" "$HOME/.local/bin/surface-adb-bridge"
  install -m 755 "$REPO_DIR/scripts/surface-power-toggles.py" "$HOME/.local/bin/surface-power-toggles"
  install -m 755 "$REPO_DIR/scripts/optimize-jev-voice.sh" "$HOME/.local/bin/optimize-jev-voice"

  install -m 644 "$REPO_DIR/desktop/surface-touch-widget.desktop" "$HOME/.local/share/applications/surface-touch-widget.desktop"
  install -m 644 "$REPO_DIR/desktop/systemd/surface-audio-priority.service" "$HOME/.config/systemd/user/surface-audio-priority.service"
  install -m 644 "$REPO_DIR/desktop/systemd/surface-audio-priority.timer" "$HOME/.config/systemd/user/surface-audio-priority.timer"
  install -m 644 "$REPO_DIR/desktop/systemd/surface-input-daemon.service" "$HOME/.config/systemd/user/surface-input-daemon.service"
  install -m 644 "$REPO_DIR/desktop/systemd/surface-adb-bridge.service" "$HOME/.config/systemd/user/surface-adb-bridge.service"
  install -m 644 "$REPO_DIR/desktop/systemd/surface-adb-bridge.timer" "$HOME/.config/systemd/user/surface-adb-bridge.timer"
  mkdir -p "$HOME/.config/systemd/user/jev-voice.service.d"
  install -m 644 "$REPO_DIR/desktop/systemd/jev-voice-surface-optimize.conf" "$HOME/.config/systemd/user/jev-voice.service.d/10-surface-optimize.conf"

  # Omarchy Bar Tray-Plugin & Akku/Thermik-Plugin installieren, falls Omarchy-Plugin-Ordner existiert
  if [[ -d "$HOME/.config/omarchy/plugins" ]] || [[ -d "$HOME/.config/omarchy" ]]; then
    mkdir -p "$HOME/.config/omarchy/plugins/surface-4-touch"
    cp -r "$REPO_DIR/desktop/omarchy-plugin/"* "$HOME/.config/omarchy/plugins/surface-4-touch/"
    if [[ -d "$REPO_DIR/desktop/omarchy-power-plugin" ]]; then
      mkdir -p "$HOME/.config/omarchy/plugins/oparchy.power"
      cp -r "$REPO_DIR/desktop/omarchy-power-plugin/"* "$HOME/.config/omarchy/plugins/oparchy.power/"
      chmod +x "$HOME/.config/omarchy/plugins/oparchy.power/cpu-stats.py"
    fi
  fi

  systemctl --user daemon-reload 2>/dev/null || true
  systemctl --user enable --now surface-input-daemon.service 2>/dev/null || true
  systemctl --user enable --now surface-adb-bridge.timer 2>/dev/null || true
  echo "OK: Benutzer-Tools und Desktop-Widget installiert."
}

run_all() {
  install_user_tools
  echo "==> [1/6] Touchscreen & linux-surface Kernel ..."
  bash "$REPO_DIR/scripts/fix-surface-touch.sh" --auto
  echo "==> [2/6] Limine Boot-Standard auf linux-surface setzen ..."
  sudo bash "$REPO_DIR/scripts/surface-boot-default.sh"
  echo "==> [3/6] Marvell WLAN/BT & Standby-Wake-Fix ..."
  sudo bash "$REPO_DIR/scripts/surface-marvell-wake-fix.sh"
  echo "==> [4/6] Bluetooth-Audio Anti-Stottern (PipeWire & Prioritaet) ..."
  bash "$REPO_DIR/scripts/surface-bt-audio-fix.sh"
  echo "==> [5/6] Auto-Kuehlung (75 C) & Auto-Governor installieren ..."
  sudo bash "$REPO_DIR/scripts/install-auto-cool.sh" true 75 balanced true
  echo "==> [6/6] SSH & Monitor-Port 8799 im lokalen WLAN freigeben ..."
  bash "$REPO_DIR/scripts/surface-port-freigeben.sh" || true
  echo ""
  echo "Alle Surface Pro 4 Fixes wurden eingerichtet! Bitte einmal neu starten."
}

if [[ "${1:-}" == "--all" ]]; then
  run_all
  exit 0
fi

while true; do
  echo ""
  echo "=== Surface Pro 4 All-in-One Installer (Omarchy / Arch) ==="
  echo "1) Komplett-Installation (alle Fixes + Desktop-Widget)"
  echo "2) Touchscreen & linux-surface Kernel (fix-surface-touch)"
  echo "3) Limine Boot-Standard auf linux-surface setzen"
  echo "4) Marvell WLAN/BT & Standby-Wake-Fix installieren"
  echo "5) Bluetooth-Audio Anti-Stottern (PipeWire + Prioritaet)"
  echo "6) Auto-Kuehlung (75 C) & Auto-Governor installieren"
  echo "7) Desktop-Widget, Omarchy Tray-Plugin & Input-Daemon installieren"
  echo "8) SSH fuer Omalauncher einrichten & Port 8799 freigeben"
  echo "0) Beenden"
  read -rp "Auswahl: " choice
  case "$choice" in
    1) run_all ;;
    2) bash "$REPO_DIR/scripts/fix-surface-touch.sh" ;;
    3) sudo bash "$REPO_DIR/scripts/surface-boot-default.sh" ;;
    4) sudo bash "$REPO_DIR/scripts/surface-marvell-wake-fix.sh" ;;
    5) install_user_tools && bash "$REPO_DIR/scripts/surface-bt-audio-fix.sh" ;;
    6) sudo bash "$REPO_DIR/scripts/install-auto-cool.sh" true 75 balanced true ;;
    7) install_user_tools ;;
    8) bash "$REPO_DIR/scripts/surface-ssh-einrichten.sh" && bash "$REPO_DIR/scripts/surface-port-freigeben.sh" ;;
    0) exit 0 ;;
    *) echo "Ungueltige Auswahl." ;;
  esac
done
