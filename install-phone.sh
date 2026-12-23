#!/usr/bin/env bash
# Installiert das Omalauncher Homescreen-Widget und alle Hilfsskripte auf dem Handy.
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WIDGET_DIR="${HOME}/.config/omalauncher/widgets"
BIN_DIR="/usr/local/bin"

mkdir -p "$WIDGET_DIR" "$BIN_DIR"

echo "==> Kopiere Omalauncher-Widget nach $WIDGET_DIR/surface-touch.owl ..."
cp "$REPO_DIR/omalauncher/surface-touch.owl" "$WIDGET_DIR/surface-touch.owl"

echo "==> Installiere Hilfsskripte nach $BIN_DIR ..."
install -m 755 "$REPO_DIR/scripts/surface-diag.sh" "$BIN_DIR/surface-diag"
install -m 755 "$REPO_DIR/scripts/surface-remote.py" "$BIN_DIR/surface-remote"
install -m 755 "$REPO_DIR/scripts/surface-omarchy-action.sh" "$BIN_DIR/surface-omarchy-action"
install -m 755 "$REPO_DIR/scripts/surface-omarchy-menu.py" "$BIN_DIR/surface-omarchy-menu"
install -m 755 "$REPO_DIR/scripts/surface-ls.py" "$BIN_DIR/surface-ls"
install -m 755 "$REPO_DIR/scripts/surface-transfer.sh" "$BIN_DIR/surface-transfer"
install -m 755 "$REPO_DIR/scripts/surface-ask-agent.sh" "$BIN_DIR/surface-ask-agent"
install -m 755 "$REPO_DIR/scripts/surface-find-usb.py" "$BIN_DIR/surface-find-usb"
install -m 755 "$REPO_DIR/scripts/surface-find-wifi.py" "$BIN_DIR/surface-find-wifi"
install -m 755 "$REPO_DIR/scripts/surface-adb-ctl.sh" "$BIN_DIR/surface-adb-ctl"
install -m 755 "$REPO_DIR/scripts/surface-ssh-shell.sh" "$BIN_DIR/surface-ssh-shell"

if command -v owl-check >/dev/null 2>&1; then
  owl-check "$WIDGET_DIR/surface-touch.owl" || true
fi

echo "Fertig! Oeffne das Widget 'Surface Touch' in Omalauncher und trage unter 'IP / Benutzer aendern' dein Surface ein."
