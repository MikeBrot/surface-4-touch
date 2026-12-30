#!/usr/bin/python3
"""Unified ON/OFF toggles for Voicebind/Whisper, Mic Visualizer, and Chrome Saver."""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

SHELL_JSON = Path.home() / ".config/omarchy/shell.json"
CHROME_FLAG_FILES = (
    Path.home() / ".config/chrome-flags.conf",
    Path.home() / ".config/chromium-flags.conf",
)
CHROME_PREFS = Path.home() / ".config/google-chrome/Default/Preferences"

CHROME_SAVER_MARKER = "# surface-chrome-saver"
CHROME_SAVER_FLAGS = (
    "--autoplay-policy=document-user-activation-required",
    "--disable-features=Prerender2,SpeculationRulesPrefetchProxy,NavigationPredictor,PreloadingHeuristicsMLModel",
)


def _run(cmd: list[str], timeout: float = 5.0) -> tuple[int, str]:
    try:
        proc = subprocess.run(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            timeout=timeout,
            check=False,
        )
        return proc.returncode, (proc.stdout or proc.stderr).strip()
    except Exception as exc:
        return 1, str(exc)


# --- Voicebind / Whisper ---

def voice_is_on() -> bool:
    rc, out = _run(["systemctl", "--user", "is-active", "jev-voice.service"])
    return rc == 0 and out == "active"


def set_voice(enabled: bool) -> str:
    if enabled:
        rc, out = _run(["systemctl", "--user", "enable", "--now", "jev-voice.service"])
        if rc != 0:
            raise RuntimeError(f"Voicebind konnte nicht gestartet werden: {out}")
        return "Voicebind / Whisper eingeschaltet"

    _run(["systemctl", "--user", "disable", "--now", "jev-voice.service"])
    # Ensure whisper-server is fully terminated if it lingered.
    _run(["pkill", "-x", "whisper-server"])
    return "Voicebind / Whisper ausgeschaltet (Autostart deaktiviert)"


# --- Omarchy Mic Visualizer ---

def mic_viz_is_on() -> bool:
    if not SHELL_JSON.is_file():
        return False
    try:
        data = json.loads(SHELL_JSON.read_text(encoding="utf-8"))
        for section in data.get("bar", {}).get("layout", {}).values():
            if not isinstance(section, list):
                continue
            for item in section:
                if isinstance(item, dict) and item.get("id") == "oparchy.mic-visualizer":
                    return bool(item.get("capture", True))
    except Exception:
        pass
    return False


def set_mic_viz(enabled: bool) -> str:
    if SHELL_JSON.is_file():
        data = json.loads(SHELL_JSON.read_text(encoding="utf-8"))
        updated = False
        for section in data.get("bar", {}).get("layout", {}).values():
            if not isinstance(section, list):
                continue
            for item in section:
                if isinstance(item, dict) and item.get("id") == "oparchy.mic-visualizer":
                    item["capture"] = bool(enabled)
                    updated = True
        if updated:
            tmp = SHELL_JSON.with_suffix(".json.tmp")
            tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
            os.replace(tmp, SHELL_JSON)

    if not enabled:
        _run(["pkill", "-f", "oparchy.mic-visualizer/mic-spectrum.py"])
        return "Mikrofon-Visualizer ausgeschaltet"
    return "Mikrofon-Visualizer eingeschaltet"


# --- Chrome No-Preload & No-Autoplay ---

def _flag_file_has_saver(path: Path) -> bool:
    if not path.is_file():
        return False
    lines = [ln.strip() for ln in path.read_text(encoding="utf-8", errors="replace").splitlines()]
    return all(flag in lines for flag in CHROME_SAVER_FLAGS)


def chrome_saver_is_on() -> bool:
    return _flag_file_has_saver(CHROME_FLAG_FILES[0])


def _update_flag_file(path: Path, enabled: bool) -> None:
    if not path.exists():
        if not enabled:
            return
        path.parent.mkdir(parents=True, exist_ok=True)
        existing_lines: list[str] = []
    else:
        existing_lines = path.read_text(encoding="utf-8", errors="replace").splitlines()

    # Remove previous managed flags and marker cleanly.
    cleaned: list[str] = []
    for ln in existing_lines:
        stripped = ln.strip()
        if stripped == CHROME_SAVER_MARKER or stripped in CHROME_SAVER_FLAGS:
            continue
        if stripped.startswith("--autoplay-policy="):
            continue
        if stripped.startswith("--disable-features=") and "Prerender2" in stripped:
            continue
        cleaned.append(ln)

    if enabled:
        cleaned.append(CHROME_SAVER_MARKER)
        cleaned.extend(CHROME_SAVER_FLAGS)

    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text("\n".join(cleaned).rstrip() + "\n", encoding="utf-8")
    os.replace(tmp, path)


def _chrome_is_running() -> bool:
    rc, _ = _run(["pgrep", "-f", "/opt/google/chrome/chrome"])
    return rc == 0


def _update_chrome_prefs(enabled: bool) -> bool:
    """Update Chrome's Default/Preferences when Chrome is closed so it sticks."""
    if _chrome_is_running() or not CHROME_PREFS.is_file():
        return False
    try:
        data = json.loads(CHROME_PREFS.read_text(encoding="utf-8"))
        net = data.setdefault("net", {})
        # 2 = NETWORK_PREDICTION_NEVER (No preloading), 1 = Standard preloading
        net["network_prediction_options"] = 2 if enabled else 1
        tmp = CHROME_PREFS.with_suffix(".tmp")
        tmp.write_text(json.dumps(data, separators=(",", ":")), encoding="utf-8")
        os.replace(tmp, CHROME_PREFS)
        return True
    except Exception:
        return False


def set_chrome_saver(enabled: bool) -> str:
    for path in CHROME_FLAG_FILES:
        _update_flag_file(path, enabled)
    _update_chrome_prefs(enabled)
    note = " (Chrome einmal neu starten)" if _chrome_is_running() else ""
    if enabled:
        return f"Chrome Sparmodus (kein Preload, kein Autoplay) AN{note}"
    return f"Chrome Sparmodus AUS (Standard){note}"


def get_status() -> dict[str, bool]:
    return {
        "voice": voice_is_on(),
        "mic_viz": mic_viz_is_on(),
        "chrome_saver": chrome_saver_is_on(),
        "chrome_running": _chrome_is_running(),
    }


def main(argv: list[str]) -> int:
    if not argv or argv[0] == "status":
        st = get_status()
        if "--json" in argv:
            print(json.dumps(st))
        else:
            print(f"Voicebind / Whisper : {'AN' if st['voice'] else 'AUS'}")
            print(f"Mikrofon-Visualizer : {'AN' if st['mic_viz'] else 'AUS'}")
            print(f"Chrome Sparmodus    : {'AN (kein Preload & kein Autoplay)' if st['chrome_saver'] else 'AUS'}")
        return 0

    target = argv[0]
    action = argv[1] if len(argv) > 1 else "toggle"

    try:
        if target == "all-off":
            msgs = [
                set_voice(False),
                set_mic_viz(False),
                set_chrome_saver(True),
            ]
            print("\n".join(msgs))
            return 0

        if target == "voice":
            want = (not voice_is_on()) if action == "toggle" else (action == "on")
            print(set_voice(want))
            return 0

        if target == "mic-viz":
            want = (not mic_viz_is_on()) if action == "toggle" else (action == "on")
            print(set_mic_viz(want))
            return 0

        if target == "chrome-saver":
            want = (not chrome_saver_is_on()) if action == "toggle" else (action == "on")
            print(set_chrome_saver(want))
            return 0
    except Exception as exc:
        print(f"Fehler: {exc}", file=sys.stderr)
        return 1

    print(
        "Verwendung: surface-power-toggles {status [--json]|all-off|voice [on|off|toggle]|mic-viz [on|off|toggle]|chrome-saver [on|off|toggle]}",
        file=sys.stderr,
    )
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
