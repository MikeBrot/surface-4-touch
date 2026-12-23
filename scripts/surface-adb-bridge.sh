#!/usr/bin/env bash
# Keeps ADB reverse tunnels (SSH 2222->22, Monitor 8799->8799) active for every connected Android device.
set -u
command -v adb >/dev/null 2>&1 || exit 0
DEVS=$(adb devices 2>/dev/null | awk 'NR>1 && $2=="device" {print $1}')
for d in $DEVS; do
  adb -s "$d" reverse tcp:2222 tcp:22 >/dev/null 2>&1 || true
  adb -s "$d" reverse tcp:8799 tcp:8799 >/dev/null 2>&1 || true
done
