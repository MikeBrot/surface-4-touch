#!/usr/bin/env python3
"""
Surface Pro 4 Touch, CPU & Wireless Control Widget for Omarchy / Arch Linux.
Clean dark touch-friendly desktop widget with compact & expanded modes.
"""
import glob
import json
import os
import platform
import shlex
import subprocess
import threading
import tkinter as tk
from tkinter import ttk

BG = "#0F1420"
CARD = "#171F30"
BORDER = "#28354D"
FG = "#EEF4FF"
MUTED = "#8EA0BF"
ACCENT = "#38BDF8"
GREEN = "#22C55E"
YELLOW = "#F59E0B"
RED = "#EF4444"


def run_out(cmd, timeout=3):
    try:
        p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, timeout=timeout)
        return p.stdout.strip(), p.returncode
    except Exception:
        return "", 1


def read_cpu_temp():
    for z in sorted(os.listdir("/sys/class/thermal")) if os.path.isdir("/sys/class/thermal") else []:
        zp = os.path.join("/sys/class/thermal", z)
        try:
            t = open(os.path.join(zp, "type")).read().strip()
            if t == "x86_pkg_temp":
                return int(open(os.path.join(zp, "temp")).read().strip()) // 1000
        except Exception:
            pass
    return 0


def find_touch_devices():
    devs = []
    try:
        with open("/proc/bus/input/devices", "r", errors="ignore") as f:
            for line in f:
                if line.startswith("N: Name="):
                    name = line.split("=", 1)[1].strip().strip('"')
                    low = name.lower()
                    if any(k in low for k in ("ipts", "touchscreen", "stylus")):
                        devs.append(name)
    except Exception:
        pass
    return devs


_PREV_CPU_STAT = None


def read_cpu_metrics():
    global _PREV_CPU_STAT
    cpu_pct = 0
    try:
        parts = open("/proc/stat").readline().split()[1:]
        vals = [int(x) for x in parts[:8]]
        idle = vals[3] + (vals[4] if len(vals) > 4 else 0)
        tot = sum(vals)
        if _PREV_CPU_STAT is not None:
            dt = tot - _PREV_CPU_STAT[0]
            di = idle - _PREV_CPU_STAT[1]
            if dt > 0:
                cpu_pct = max(0, min(100, round((dt - di) * 100 / dt)))
        _PREV_CPU_STAT = (tot, idle)
    except Exception:
        pass

    freqs = []
    for p in sorted(
        glob.glob("/sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq"),
        key=lambda s: int(s.split("/cpu")[2].split("/")[0]),
    ):
        try:
            khz = int(open(p).read().strip())
            if khz > 0:
                freqs.append(round(khz / 1000.0))
        except Exception:
            pass
    avg_mhz = round(sum(freqs) / len(freqs)) if freqs else 0

    pairs = set()
    for p in glob.glob("/sys/devices/system/cpu/cpu[0-9]*/topology/core_id"):
        d = os.path.dirname(p)
        try:
            pairs.add((int(open(os.path.join(d, "physical_package_id")).read().strip()), int(open(p).read().strip())))
        except Exception:
            pass
    threads = os.cpu_count() or len(freqs)
    cores = len(pairs) if pairs else threads
    return cpu_pct, avg_mhz, cores, threads, freqs


def collect_status():
    kernel = platform.release()
    is_surface = "surface" in kernel.lower()
    iptsd_units, _ = run_out(["systemctl", "list-units", "--type=service", "--state=active", "--no-legend", "iptsd*"])
    _, pg_rc = run_out(["pgrep", "-x", "iptsd"])
    iptsd_ok = bool(iptsd_units.strip()) or (pg_rc == 0)
    devs = find_touch_devices()
    temp_c = read_cpu_temp()
    cpu_pct, cpu_freq_mhz, cpu_cores, cpu_threads, cpu_core_freqs = read_cpu_metrics()
    nt_path = "/sys/devices/system/cpu/intel_pstate/no_turbo"
    turbo_on = True
    try:
        if os.path.exists(nt_path):
            turbo_on = open(nt_path).read().strip() == "0"
    except Exception:
        pass
    profile, _ = run_out(["powerprofilesctl", "get"])
    thermald_ok = run_out(["systemctl", "is-active", "thermald"])[0] == "active"
    bt_ok = run_out(["systemctl", "is-active", "bluetooth"])[0] == "active"
    marvell_ok = os.path.exists("/etc/modprobe.d/surface-marvell.conf")
    wake_ok = os.path.exists("/usr/lib/systemd/system-sleep/surface-resume.sh")
    wifi_ps_out, _ = run_out(["iw", "dev", "wlp1s0", "get", "power_save"])
    wifi_ps_on = "on" in wifi_ps_out.lower()

    def rd(path, default=""):
        try:
            return open(path).read().strip() if os.path.exists(path) else default
        except Exception:
            return default

    bat_pct = int(rd("/sys/class/power_supply/BAT1/capacity", "0") or 0)
    bat_status = rd("/sys/class/power_supply/BAT1/status", "Unknown")
    ac_online = rd("/sys/class/power_supply/ADP1/online", "0") == "1"
    power_w = round(int(rd("/sys/class/power_supply/BAT1/power_now", "0") or 0) / 1000000.0, 1)
    ef = int(rd("/sys/class/power_supply/BAT1/energy_full", "0") or 0)
    ed = int(rd("/sys/class/power_supply/BAT1/energy_full_design", "1") or 1)
    bat_health = round(ef * 100 / ed) if ed > 0 else 0
    bat_cycles = int(rd("/sys/class/power_supply/BAT1/cycle_count", "0") or 0)

    ssid_raw, _ = run_out(["nmcli", "-t", "-f", "active,ssid", "dev", "wifi"])
    wifi_ssid = next((l.split(":", 1)[1] for l in ssid_raw.splitlines() if l.startswith("yes:")), "")
    bt_raw, _ = run_out(["bluetoothctl", "devices", "Connected"])
    bt_devs = [l.split(" ", 2)[2] for l in bt_raw.splitlines() if len(l.split(" ", 2)) >= 3]
    usb_raw, _ = run_out(["lsblk", "-ndo", "NAME,SIZE,TRAN,MODEL"])
    usb_disks = [l.strip() for l in usb_raw.splitlines() if " usb " in f" {l} "]

    toggles = {"voice": False, "mic_viz": False, "chrome_saver": False, "chrome_running": False}
    tog_bin = os.path.expanduser("~/.local/bin/surface-power-toggles")
    tog_raw, tog_rc = run_out([tog_bin, "status", "--json"], timeout=2)
    if tog_rc == 0 and tog_raw:
        try:
            toggles.update(json.loads(tog_raw))
        except Exception:
            pass

    issues = []
    if not is_surface:
        issues.append("Falscher Kernel aktiv — in linux-surface neu starten")
    if not iptsd_ok:
        issues.append("Touch-Dienst iptsd läuft nicht")
    if not devs:
        issues.append("Kein IPTS Touchscreen-Gerät erkannt")
    if temp_c >= 68:
        issues.append(f"CPU warm ({temp_c} °C) — Kühl-Modus (Turbo aus) testen")
    if not thermald_ok:
        issues.append("Überhitzungsschutz thermald läuft nicht")
    if not bt_ok:
        issues.append("Bluetooth-Dienst ist aus — Bluetooth Reset nutzen")
    if not marvell_ok:
        issues.append("Marvell WLAN/BT-Fix fehlt noch")
    if not wake_ok:
        issues.append("Standby Wake-Fix fehlt noch")
    if wifi_ps_on:
        issues.append("WLAN-Stromsparmodus ist aktiv")
    if not ac_online and 0 < bat_pct <= 20:
        issues.append(f"Akku niedrig ({bat_pct}%) — bitte laden")

    return {
        "kernel": kernel,
        "is_surface": is_surface,
        "iptsd_ok": iptsd_ok,
        "touch_devs": devs,
        "touch_ok": is_surface and iptsd_ok and len(devs) > 0,
        "temp_c": temp_c,
        "cpu_pct": cpu_pct,
        "cpu_freq_mhz": cpu_freq_mhz,
        "cpu_cores": cpu_cores,
        "cpu_threads": cpu_threads,
        "cpu_core_freqs": cpu_core_freqs,
        "turbo_on": turbo_on,
        "profile": profile or "balanced",
        "thermald_ok": thermald_ok,
        "bt_ok": bt_ok,
        "marvell_ok": marvell_ok,
        "wake_ok": wake_ok,
        "bat_pct": bat_pct,
        "bat_status": bat_status,
        "ac_online": ac_online,
        "power_w": power_w,
        "bat_health": bat_health,
        "bat_cycles": bat_cycles,
        "wifi_ssid": wifi_ssid,
        "bt_devs": bt_devs,
        "usb_disks": usb_disks,
        "toggles": toggles,
        "issues": issues,
    }


class SurfaceWidgetApp(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Surface 4 Touch Widget")
        self.configure(bg=BG)
        self.resizable(True, True)
        self.compact = False
        self.cur_w = 350
        self.cur_h = 560
        self.geometry(f"{self.cur_w}x{self.cur_h}")
        self.minsize(250, 140)
        self.after(250, self._float_in_hyprland)

        self.var_act = tk.IntVar(value=24)
        self.var_deact = tk.IntVar(value=20)
        self.var_stab = tk.IntVar(value=4)      # hundredths cm
        self.var_sizemax = tk.IntVar(value=20)  # tenths cm
        self.var_overshoot = tk.IntVar(value=5) # tenths cm
        self.var_palm = tk.BooleanVar(value=True)
        self.var_stylus_lock = tk.BooleanVar(value=True)
        self.var_touch = tk.BooleanVar(value=True)
        self.var_stylus = tk.BooleanVar(value=True)
        self.var_charge_limit = tk.IntVar(value=80)
        self.var_charge_alert = tk.BooleanVar(value=False)
        self.var_auto_cool = tk.BooleanVar(value=True)
        self.var_auto_cool_temp = tk.IntVar(value=75)
        self.var_cpu_max = tk.IntVar(value=100)
        self.var_msg = tk.StringVar(value="Bereit")

        self._style()
        self._build_ui()
        self.refresh_status()

    def _style(self):
        s = ttk.Style(self)
        try:
            s.theme_use("clam")
        except Exception:
            pass
        s.configure("TScale", background=CARD, troughcolor="#0B101A", sliderthickness=22)

    def _card(self, parent, border=BORDER):
        f = tk.Frame(parent, bg=CARD, highlightbackground=border, highlightthickness=1, padx=9, pady=7)
        f.pack(fill="x", padx=8, pady=4)
        return f

    def _btn(self, parent, text, cmd, bg="#22304A", fg=FG):
        b = tk.Button(
            parent, text=text, command=cmd, bg=bg, fg=fg,
            activebackground=ACCENT, activeforeground="#081018",
            relief="flat", bd=0, padx=7, pady=5,
            font=("Sans", 9, "bold"), cursor="hand2"
        )
        return b

    def _build_ui(self):
        # Top compact header bar
        hdr = tk.Frame(self, bg=CARD, highlightbackground=BORDER, highlightthickness=1, padx=9, pady=7)
        hdr.pack(fill="x", padx=8, pady=(7, 4))

        top_row = tk.Frame(hdr, bg=CARD)
        top_row.pack(fill="x")
        self.lbl_title = tk.Label(top_row, text="Surface 4", bg=CARD, fg=FG, font=("Sans", 11, "bold"))
        self.lbl_title.pack(side="left")

        self.btn_mode = tk.Button(
            top_row, text="Klein", command=self.toggle_compact,
            bg="#22304A", fg=ACCENT, relief="flat", padx=6, pady=2, font=("Sans", 8, "bold"), cursor="hand2"
        )
        self.btn_mode.pack(side="right")

        tk.Button(
            top_row, text="+", command=lambda: self.step_size(50, 70),
            bg="#22304A", fg=FG, relief="flat", padx=6, pady=2, font=("Sans", 8, "bold"), cursor="hand2"
        ).pack(side="right", padx=(0, 3))
        tk.Button(
            top_row, text="-", command=lambda: self.step_size(-50, -70),
            bg="#22304A", fg=FG, relief="flat", padx=6, pady=2, font=("Sans", 8, "bold"), cursor="hand2"
        ).pack(side="right", padx=(0, 3))

        self.lbl_badge = tk.Label(top_row, text="...", bg=CARD, fg=GREEN, font=("Sans", 9, "bold"), padx=6)
        self.lbl_badge.pack(side="right")

        self.lbl_sub = tk.Label(hdr, text="Lade Status...", bg=CARD, fg=MUTED, font=("Sans", 8), anchor="w")
        self.lbl_sub.pack(fill="x", pady=(3, 0))

        self.lbl_msg = tk.Label(hdr, textvariable=self.var_msg, bg=CARD, fg=ACCENT, font=("Sans", 8), anchor="w")
        self.lbl_msg.pack(fill="x", pady=(1, 0))

        # Top tab switcher inside Surface widget: Steuerung | Menü
        self.tab_bar = tk.Frame(self, bg=BG)
        self.tab_bar.pack(fill="x", padx=8, pady=(0, 4))
        self.btn_tab_ctrl = self._btn(self.tab_bar, "Steuerung", lambda: self.set_tab("ctrl"), bg="#0C4A6E")
        self.btn_tab_ctrl.pack(side="left", fill="x", expand=True, padx=(0, 3))
        self.btn_tab_menu = self._btn(self.tab_bar, "Menü & Apps", lambda: self.set_tab("menu"), bg="#22304A")
        self.btn_tab_menu.pack(side="left", fill="x", expand=True, padx=(3, 0))

        # Pinned bottom tablet bar: big SUPER and SUPER + SPACE buttons (always visible)
        bot = tk.Frame(self, bg=CARD, highlightbackground=ACCENT, highlightthickness=1, padx=8, pady=7)
        bot.pack(side="bottom", fill="x", padx=8, pady=(4, 8))
        tk.Button(
            bot, text="SUPER", command=self.press_super,
            bg="#0C4A6E", fg=FG, activebackground=ACCENT, activeforeground="#081018",
            relief="flat", bd=0, padx=10, pady=12, font=("Sans", 11, "bold"), cursor="hand2"
        ).pack(side="left", fill="x", expand=True, padx=(0, 5))
        tk.Button(
            bot, text="SUPER + SPACE", command=self.press_super_space,
            bg="#15803D", fg=FG, activebackground=GREEN, activeforeground="#081018",
            relief="flat", bd=0, padx=10, pady=12, font=("Sans", 11, "bold"), cursor="hand2"
        ).pack(side="left", fill="x", expand=True, padx=(5, 0))

        # Menu & Tablet Quick Actions tab (hidden initially)
        self.menu_wrap = tk.Frame(self, bg=BG)
        cm = self._card(self.menu_wrap, border=ACCENT)
        tk.Label(cm, text="TABLET MENÜ & SCHNELLSTART", bg=CARD, fg=ACCENT, font=("Sans", 9, "bold"), anchor="w").pack(fill="x", pady=(0, 8))

        mr1 = tk.Frame(cm, bg=CARD); mr1.pack(fill="x", pady=3)
        self._btn(mr1, "Omarchy Menü", self.press_super_space, bg="#15803D").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(mr1, "Alle Apps", lambda: self.run_user(["omarchy-shell", "ipc", "omarchy.dock.apps"], "App-Übersicht geöffnet"), bg="#0C4A6E").pack(side="left", fill="x", expand=True, padx=(4, 0))

        mr2 = tk.Frame(cm, bg=CARD); mr2.pack(fill="x", pady=3)
        self._btn(mr2, "Terminal", lambda: self.run_user(["xdg-terminal-exec"], "Terminal gestartet")).pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(mr2, "Browser", lambda: self.run_user(["omarchy-launch-browser"], "Browser gestartet")).pack(side="left", fill="x", expand=True, padx=(4, 0))

        mr3 = tk.Frame(cm, bg=CARD); mr3.pack(fill="x", pady=3)
        self._btn(mr3, "Dateimanager", lambda: self.run_user(["omarchy-launch-files"], "Dateimanager gestartet")).pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(mr3, "Super-Taste", self.press_super, bg="#0C4A6E").pack(side="left", fill="x", expand=True, padx=(4, 0))

        mr4 = tk.Frame(cm, bg=CARD); mr4.pack(fill="x", pady=3)
        self._btn(mr4, "◀ Workspace", lambda: self.run_user(["hyprctl", "dispatch", "workspace", "e-1"], "Vorheriger Workspace")).pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(mr4, "Workspace ▶", lambda: self.run_user(["hyprctl", "dispatch", "workspace", "e+1"], "Nächster Workspace")).pack(side="left", fill="x", expand=True, padx=(4, 0))

        mr5 = tk.Frame(cm, bg=CARD); mr5.pack(fill="x", pady=3)
        self._btn(mr5, "Vollbild", lambda: self.run_user(["hyprctl", "dispatch", "fullscreen", "1"], "Vollbild umgeschaltet"), bg="#78350F").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(mr5, "Fenster zu", lambda: self.run_user(["hyprctl", "dispatch", "killactive"], "Aktives Fenster geschlossen"), bg="#7F1D1D").pack(side="left", fill="x", expand=True, padx=(4, 0))

        self.active_tab = "ctrl"

        # Scrollable main container (hidden in compact mode)
        self.body_wrap = tk.Frame(self, bg=BG)
        self.body_wrap.pack(fill="both", expand=True)

        canvas = tk.Canvas(self.body_wrap, bg=BG, highlightthickness=0)
        scrollbar = tk.Scrollbar(self.body_wrap, orient="vertical", command=canvas.yview)
        self.scroll_frame = tk.Frame(canvas, bg=BG)
        self.scroll_frame.bind("<Configure>", lambda e: canvas.configure(scrollregion=canvas.bbox("all")))
        win_id = canvas.create_window((0, 0), window=self.scroll_frame, anchor="nw")
        canvas.bind("<Configure>", self._on_canvas_resize)
        self._canvas = canvas
        self._win_id = win_id
        canvas.configure(yscrollcommand=scrollbar.set)
        canvas.pack(side="left", fill="both", expand=True)
        scrollbar.pack(side="right", fill="y")

        grip = ttk.Sizegrip(self)
        grip.place(relx=1.0, rely=1.0, anchor="se")

        # 1. Problems card
        self.card_issues = self._card(self.scroll_frame, border=YELLOW)
        self.lbl_issues_hdr = tk.Label(self.card_issues, text="ERKANNTE PROBLEME", bg=CARD, fg=YELLOW, font=("Sans", 9, "bold"), anchor="w")
        self.lbl_issues_hdr.pack(fill="x")
        self.lbl_issues = tk.Label(self.card_issues, text="Prüfe...", bg=CARD, fg=FG, font=("Sans", 8), justify="left", anchor="w", wraplength=300)
        self.lbl_issues.pack(fill="x", pady=(4, 0))

        # 1b. Battery & Charging Control
        self.card_bat = self._card(self.scroll_frame)
        brow = tk.Frame(self.card_bat, bg=CARD)
        brow.pack(fill="x")
        tk.Label(brow, text="AKKU & LADEKONTROLLE", bg=CARD, fg=ACCENT, font=("Sans", 9, "bold")).pack(side="left")
        self.lbl_bat_top = tk.Label(brow, text="...", bg=CARD, fg=GREEN, font=("Sans", 10, "bold"))
        self.lbl_bat_top.pack(side="right")
        self.pb_bat = ttk.Progressbar(self.card_bat, maximum=100, value=0)
        self.pb_bat.pack(fill="x", pady=(6, 4))
        self.lbl_bat_info = tk.Label(self.card_bat, text="Lade Akkudaten...", bg=CARD, fg=MUTED, font=("Sans", 9), anchor="w")
        self.lbl_bat_info.pack(fill="x")
        self._slider(self.card_bat, "Ladelimit-Warnung", self.var_charge_limit, 50, 100, lambda v: f"{v}%")
        tk.Checkbutton(
            self.card_bat, text="Info-Hinweis bei erreichtem Ladeziel",
            variable=self.var_charge_alert, bg=CARD, fg=FG, selectcolor="#0F172A",
            activebackground=CARD, activeforeground=FG, font=("Sans", 8), anchor="w"
        ).pack(fill="x", pady=(2, 0))

        # 2. Touch Focus & Sliders
        c_touch = self._card(self.scroll_frame)
        tk.Label(c_touch, text="TOUCH-FOKUS & EINGABE", bg=CARD, fg=ACCENT, font=("Sans", 9, "bold"), anchor="w").pack(fill="x", pady=(0, 6))

        prow1 = tk.Frame(c_touch, bg=CARD)
        prow1.pack(fill="x", pady=2)
        self._btn(prow1, "Finger (grob)", self.preset_finger, bg="#14532D").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(prow1, "Fokus (präzise)", self.preset_focus, bg="#0C4A6E").pack(side="left", fill="x", expand=True, padx=(4, 0))

        prow2 = tk.Frame(c_touch, bg=CARD)
        prow2.pack(fill="x", pady=(4, 8))
        self._btn(prow2, "Standard", self.preset_default).pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(prow2, "Sensibel", self.preset_sensitive, bg="#78350F").pack(side="left", fill="x", expand=True, padx=(4, 0))

        self._slider(c_touch, "Fokus-Stabilisierung (Anti-Wackel)", self.var_stab, 2, 30, lambda v: f"{v/100:.2f} cm")
        self._slider(c_touch, "Fingerspitzen-Filter (max. Größe)", self.var_sizemax, 10, 30, lambda v: f"{v/10:.1f} cm")
        self._slider(c_touch, "Empfindlichkeit (kleiner = sensibler)", self.var_act, 8, 45, lambda v: f"{v}")
        self._slider(c_touch, "Loslass-Schwelle", self.var_deact, 6, 40, lambda v: f"{v}")
        self._slider(c_touch, "Rand-Toleranz (Overshoot)", self.var_overshoot, 0, 20, lambda v: f"{v/10:.1f} cm")

        trow = tk.Frame(c_touch, bg=CARD)
        trow.pack(fill="x", pady=(6, 4))
        for text, var in [("Handballen", self.var_palm), ("Stift-Sperre", self.var_stylus_lock), ("Touch", self.var_touch), ("Stift", self.var_stylus)]:
            cb = tk.Checkbutton(
                trow, text=text, variable=var, bg=CARD, fg=FG, selectcolor="#0F172A",
                activebackground=CARD, activeforeground=FG, font=("Sans", 9)
            )
            cb.pack(side="left", expand=True)

        self._btn(c_touch, "Touch-Einstellungen anwenden", self.apply_touch, bg="#15803D").pack(fill="x", pady=(6, 0))

        # 3. CPU & Cooling
        c_cpu = self._card(self.scroll_frame)
        tk.Label(c_cpu, text="PROZESSOR & THERMIK", bg=CARD, fg=ACCENT, font=("Sans", 9, "bold"), anchor="w").pack(fill="x", pady=(0, 4))
        self.lbl_cpu_live = tk.Label(c_cpu, text="CPU: lade Auslastung, Takt & Kerne...", bg=CARD, fg=FG, font=("Sans", 8), justify="left", anchor="w", wraplength=300)
        self.lbl_cpu_live.pack(fill="x", pady=(0, 6))
        crow1 = tk.Frame(c_cpu, bg=CARD)
        crow1.pack(fill="x", pady=2)
        self._btn(crow1, "Kühl (Turbo aus)", lambda: self.run_admin(
            "powerprofilesctl set power-saver && echo 1 > /sys/devices/system/cpu/intel_pstate/no_turbo",
            "Kühl-Modus (Turbo aus) aktiv!"
        ), bg="#14532D").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(crow1, "Ausgewogen", lambda: self.run_admin(
            "powerprofilesctl set balanced && echo 0 > /sys/devices/system/cpu/intel_pstate/no_turbo",
            "Profil Ausgewogen aktiv!"
        ), bg="#0C4A6E").pack(side="left", fill="x", expand=True, padx=(4, 0))

        crow2 = tk.Frame(c_cpu, bg=CARD)
        crow2.pack(fill="x", pady=(4, 0))
        self._btn(crow2, "Leistung", lambda: self.run_admin(
            "powerprofilesctl set performance && echo 0 > /sys/devices/system/cpu/intel_pstate/no_turbo",
            "Profil Leistung aktiv!"
        ), bg="#7F1D1D").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(crow2, "Ruhezustand", lambda: self.run_admin(
            "systemctl hibernate",
            "Starte Ruhezustand..."
        )).pack(side="left", fill="x", expand=True, padx=(4, 0))

        self._slider(c_cpu, "Max. CPU-Leistung (P-State)", self.var_cpu_max, 30, 100, lambda v: f"{v}%")
        self._btn(c_cpu, "CPU-Limit anwenden", self.apply_cpu_max, bg="#0C4A6E").pack(fill="x", pady=(2, 6))

        self._slider(c_cpu, "Auto-Sparmodus ab Temperatur", self.var_auto_cool_temp, 55, 90, lambda v: f"{v} °C")
        crow3 = tk.Frame(c_cpu, bg=CARD)
        crow3.pack(fill="x", pady=(4, 0))
        tk.Checkbutton(
            crow3, text="Auto-Stufe aktiv", variable=self.var_auto_cool,
            bg=CARD, fg=FG, selectcolor="#0F172A", activebackground=CARD, activeforeground=FG, font=("Sans", 8)
        ).pack(side="left")
        self._btn(crow3, "Auto anwenden", self.apply_auto_cool, bg="#78350F").pack(side="right")

        # 3b. Hintergrund-Dienste & Chrome-Sparmodus (Ein / Aus)
        c_svc = self._card(self.scroll_frame)
        tk.Label(c_svc, text="DIENSTE & CHROME-SPARMODUS (EIN / AUS)", bg=CARD, fg=ACCENT, font=("Sans", 9, "bold"), anchor="w").pack(fill="x", pady=(0, 4))
        self.lbl_svc_info = tk.Label(
            c_svc,
            text="Schaltet CPU-Fresser & Chrome-Preload/Autoplay direkt um.",
            bg=CARD, fg=MUTED, font=("Sans", 8), justify="left", anchor="w", wraplength=300
        )
        self.lbl_svc_info.pack(fill="x", pady=(0, 6))

        srow1 = tk.Frame(c_svc, bg=CARD)
        srow1.pack(fill="x", pady=(0, 4))
        self.btn_tog_voice = self._btn(srow1, "Voicebind: ...", lambda: self.run_toggle(["voice", "toggle"]))
        self.btn_tog_voice.pack(side="left", fill="x", expand=True, padx=(0, 4))
        self.btn_tog_mic = self._btn(srow1, "Mic-Visualizer: ...", lambda: self.run_toggle(["mic-viz", "toggle"]))
        self.btn_tog_mic.pack(side="left", fill="x", expand=True, padx=(4, 0))

        srow2 = tk.Frame(c_svc, bg=CARD)
        srow2.pack(fill="x", pady=(0, 4))
        self.btn_tog_chrome = self._btn(srow2, "Chrome Kein Preload/Autoplay: ...", lambda: self.run_toggle(["chrome-saver", "toggle"]))
        self.btn_tog_chrome.pack(fill="x")

        self._btn(c_svc, "Alle Stromfresser AUS", lambda: self.run_toggle(["all-off"]), bg="#7F1D1D").pack(fill="x")

        # 4. WLAN, Bluetooth, USB & Standby
        c_net = self._card(self.scroll_frame)
        tk.Label(c_net, text="VERBINDUNGEN: WLAN, BLUETOOTH & USB", bg=CARD, fg=ACCENT, font=("Sans", 9, "bold"), anchor="w").pack(fill="x", pady=(0, 4))
        self.lbl_conn = tk.Label(c_net, text="Lade Verbindungen...", bg=CARD, fg=MUTED, font=("Sans", 8), justify="left", anchor="w", wraplength=300)
        self.lbl_conn.pack(fill="x", pady=(0, 6))
        nrow_usb = tk.Frame(c_net, bg=CARD)
        nrow_usb.pack(fill="x", pady=(0, 4))
        self._btn(nrow_usb, "USB sicher auswerfen", lambda: self.run_admin(
            "for d in $(lsblk -ndo NAME,TRAN | awk '$2==\"usb\" {print $1}'); do for p in /dev/${d}*; do umount \"$p\" 2>/dev/null || true; done; udisksctl power-off -b \"/dev/$d\" 2>/dev/null || true; done",
            "Alle USB-Laufwerke sicher ausgeworfen!"
        ), bg="#78350F").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(nrow_usb, "WLAN PowerSave aus", lambda: self.run_admin(
            "iw dev wlp1s0 set power_save off",
            "WLAN-Stromsparmodus ausgeschaltet!"
        )).pack(side="left", fill="x", expand=True, padx=(4, 0))
        nrow1 = tk.Frame(c_net, bg=CARD)
        nrow1.pack(fill="x", pady=2)
        marvell_cmd = (
            "printf 'options mwifiex disable_auto_ds=1\\noptions btusb enable_autosuspend=n\\n' > /etc/modprobe.d/surface-marvell.conf && "
            "printf '[device]\\nwifi.scan-rand-mac-address=no\\n' > /etc/NetworkManager/conf.d/90-surface-marvell.conf && "
            "cat > /usr/lib/systemd/system-sleep/surface-resume.sh <<'HOOK'\n"
            "#!/bin/sh\n"
            "case \"$1\" in\n"
            "  post)\n"
            "    iw dev wlp1s0 set power_save off 2>/dev/null || true\n"
            "    rfkill block bluetooth 2>/dev/null || true\n"
            "    sleep 1\n"
            "    rfkill unblock bluetooth 2>/dev/null || true\n"
            "    systemctl restart bluetooth 2>/dev/null || true\n"
            "    systemctl stop surface-touch-resume-check.service 2>/dev/null || true\n"
            "    systemctl reset-failed surface-touch-resume-check.service 2>/dev/null || true\n"
            "    systemd-run --no-block --collect --unit=surface-touch-resume-check /bin/sh -c '\n"
            "      sleep 4\n"
            "      if pgrep -x iptsd >/dev/null 2>&1 && systemctl list-units --plain --type=service --state=active --no-legend \"iptsd*\" | grep -q .; then\n"
            "        exit 0\n"
            "      fi\n"
            "      for u in $(systemctl list-units --plain --type=service --all --no-legend \"iptsd*\" | awk \"{print \\$1}\"); do\n"
            "        systemctl stop \"$u\" 2>/dev/null || true\n"
            "        systemctl reset-failed \"$u\" 2>/dev/null || true\n"
            "      done\n"
            "      modprobe -r ipts 2>/dev/null || true\n"
            "      sleep 1\n"
            "      modprobe ipts 2>/dev/null || true\n"
            "      sleep 2\n"
            "      if ! pgrep -x iptsd >/dev/null 2>&1; then\n"
            "        dev=$(iptsd-find-hidraw 2>/dev/null | head -n1)\n"
            "        if [ -n \"$dev\" ]; then\n"
            "          systemctl start \"iptsd@$(systemd-escape --path \"$dev\").service\" 2>/dev/null || true\n"
            "        fi\n"
            "      fi\n"
            "    ' >/dev/null 2>&1 || true\n"
            "    ;;\n"
            "esac\n"
            "HOOK\n"
            "chmod +x /usr/lib/systemd/system-sleep/surface-resume.sh && "
            "iw dev wlp1s0 set power_save off 2>/dev/null || true"
        )
        self._btn(nrow1, "Marvell & Wake-Fix", lambda: self.run_admin(marvell_cmd, "Marvell WLAN/BT & Standby-Fix installiert!"), bg="#15803D").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(nrow1, "Bluetooth Reset", lambda: self.run_admin(
            "rfkill block bluetooth 2>/dev/null || true; sleep 1; rfkill unblock bluetooth 2>/dev/null || true && systemctl restart bluetooth && bluetoothctl power on",
            "Bluetooth neu gestartet!"
        ), bg="#0C4A6E").pack(side="left", fill="x", expand=True, padx=(4, 0))

        nrow2 = tk.Frame(c_net, bg=CARD)
        nrow2.pack(fill="x", pady=(4, 0))
        self._btn(nrow2, "iptsd Neustart", lambda: self.run_admin(
            "for u in $(systemctl list-units --plain --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do systemctl stop \"$u\" 2>/dev/null || true; systemctl reset-failed \"$u\" 2>/dev/null || true; done; modprobe -r ipts 2>/dev/null || true; sleep 1; modprobe ipts 2>/dev/null || true; sleep 2; if ! pgrep -x iptsd >/dev/null 2>&1; then dev=$(iptsd-find-hidraw 2>/dev/null | head -n1); [ -n \"$dev\" ] && systemctl start \"iptsd@$(systemd-escape --path \"$dev\").service\"; fi; pgrep -x iptsd >/dev/null 2>&1",
            "iptsd neu gestartet!"
        ), bg="#78350F").pack(side="left", fill="x", expand=True, padx=(0, 4))
        self._btn(nrow2, "Aktualisieren", self.refresh_status).pack(side="left", fill="x", expand=True, padx=(4, 0))

    def _slider(self, parent, label, var, lo, hi, fmt):
        row = tk.Frame(parent, bg=CARD)
        row.pack(fill="x", pady=(4, 0))
        tk.Label(row, text=label, bg=CARD, fg=FG, font=("Sans", 9)).pack(side="left")
        val_lbl = tk.Label(row, text=fmt(var.get()), bg=CARD, fg=ACCENT, font=("Sans", 9, "bold"))
        val_lbl.pack(side="right")

        def on_move(v):
            iv = int(round(float(v)))
            var.set(iv)
            val_lbl.config(text=fmt(iv))

        sc = ttk.Scale(parent, from_=lo, to=hi, orient="horizontal", value=var.get(), command=on_move)
        sc.pack(fill="x", pady=(0, 2))
        var.trace_add("write", lambda *_: (sc.set(var.get()), val_lbl.config(text=fmt(var.get()))))

    def _hypr_env(self):
        env = os.environ.copy()
        uid = os.getuid()
        hdir = f"/run/user/{uid}/hypr"
        if "HYPRLAND_INSTANCE_SIGNATURE" not in env and os.path.isdir(hdir):
            sigs = [d for d in os.listdir(hdir) if os.path.isdir(os.path.join(hdir, d))]
            if sigs:
                env["HYPRLAND_INSTANCE_SIGNATURE"] = sigs[0]
        return env

    def _float_in_hyprland(self):
        env = self._hypr_env()
        sel = "title:Surface 4 Touch Widget"
        subprocess.run(["hyprctl", "dispatch", "setfloating", sel], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        subprocess.run(["hyprctl", "dispatch", "resizewindowpixel", f"exact {self.cur_w} {self.cur_h},{sel}"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def _on_canvas_resize(self, e):
        self._canvas.itemconfig(self._win_id, width=e.width)
        wl = max(180, e.width - 44)
        self.lbl_issues.config(wraplength=wl)
        self.lbl_conn.config(wraplength=wl)

    def step_size(self, dw, dh):
        if self.compact:
            self.toggle_compact()
        self.cur_w = max(260, min(900, self.cur_w + dw))
        self.cur_h = max(260, min(860, self.cur_h + dh))
        self.geometry(f"{self.cur_w}x{self.cur_h}")
        env = self._hypr_env()
        subprocess.run(["hyprctl", "dispatch", "resizewindowpixel", f"exact {self.cur_w} {self.cur_h},title:Surface 4 Touch Widget"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def run_user(self, cmd, msg):
        env = self._hypr_env()
        subprocess.Popen(cmd, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.var_msg.set(msg)

    def set_tab(self, tab):
        self.active_tab = tab
        if self.compact:
            self.toggle_compact()
        if tab == "menu":
            self.body_wrap.pack_forget()
            self.menu_wrap.pack(fill="both", expand=True)
            self.btn_tab_menu.config(bg="#0C4A6E")
            self.btn_tab_ctrl.config(bg="#22304A")
        else:
            self.menu_wrap.pack_forget()
            self.body_wrap.pack(fill="both", expand=True)
            self.btn_tab_ctrl.config(bg="#0C4A6E")
            self.btn_tab_menu.config(bg="#22304A")

    def press_super(self):
        env = self._hypr_env()
        subprocess.Popen(["wtype", "-k", "Super_L"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.var_msg.set("Super-Taste gesendet")

    def press_super_space(self):
        env = self._hypr_env()
        subprocess.Popen(
            ["omarchy-shell", "shell", "toggle", "omarchy.menu", '{"menu":"root"}'],
            env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
        )
        self.var_msg.set("Super + Space (Omarchy-Menü) ausgelöst")

    def toggle_compact(self):
        self.compact = not self.compact
        env = self._hypr_env()
        if self.compact:
            self.body_wrap.pack_forget()
            self.menu_wrap.pack_forget()
            self.tab_bar.pack_forget()
            self.btn_mode.config(text="Öffnen")
            self.geometry("290x150")
            subprocess.run(["hyprctl", "dispatch", "resizewindowpixel", "exact 290 150,title:Surface 4 Touch Widget"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        else:
            self.tab_bar.pack(fill="x", padx=8, pady=(0, 4))
            if self.active_tab == "menu":
                self.menu_wrap.pack(fill="both", expand=True)
            else:
                self.body_wrap.pack(fill="both", expand=True)
            self.btn_mode.config(text="Klein")
            self.geometry(f"{self.cur_w}x{self.cur_h}")
            subprocess.run(["hyprctl", "dispatch", "resizewindowpixel", f"exact {self.cur_w} {self.cur_h},title:Surface 4 Touch Widget"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def preset_finger(self):
        self.var_act.set(18); self.var_deact.set(14); self.var_stab.set(25)
        self.var_sizemax.set(28); self.var_overshoot.set(10)
        self.var_palm.set(True); self.var_stylus_lock.set(True)
        self.var_msg.set("Finger-Profil (grob) gewählt — jetzt Anwenden drücken")

    def preset_focus(self):
        self.var_act.set(26); self.var_deact.set(20); self.var_stab.set(14)
        self.var_sizemax.set(15); self.var_overshoot.set(3)
        self.var_palm.set(True); self.var_stylus_lock.set(True)
        self.var_msg.set("Fokus-Profil (präzise) gewählt — jetzt Anwenden drücken")

    def preset_default(self):
        self.var_act.set(24); self.var_deact.set(20); self.var_stab.set(4)
        self.var_sizemax.set(20); self.var_overshoot.set(5)
        self.var_palm.set(True); self.var_stylus_lock.set(True)
        self.var_touch.set(True); self.var_stylus.set(True)
        self.var_msg.set("Standard-Profil gewählt — jetzt Anwenden drücken")

    def preset_sensitive(self):
        self.var_act.set(16); self.var_deact.set(12); self.var_stab.set(3)
        self.var_sizemax.set(22); self.var_overshoot.set(6)
        self.var_msg.set("Sensibel-Profil gewählt — jetzt Anwenden drücken")

    def apply_touch(self):
        act = self.var_act.get()
        deact = min(self.var_deact.get(), act)
        stab = f"{self.var_stab.get()/100:.2f}"
        sz = f"{self.var_sizemax.get()/10:.1f}"
        ov = f"{self.var_overshoot.get()/10:.1f}"
        conf = (
            "[Config]\n\n"
            "[Touchscreen]\n"
            f"Disable = {'false' if self.var_touch.get() else 'true'}\n"
            f"DisableOnPalm = {'true' if self.var_palm.get() else 'false'}\n"
            f"DisableOnStylus = {'true' if self.var_stylus_lock.get() else 'false'}\n"
            f"Overshoot = {ov}\n\n"
            "[Contacts]\n"
            f"ActivationThreshold = {act}\n"
            f"DeactivationThreshold = {deact}\n"
            f"PositionThresholdMin = {stab}\n"
            "SizeMin = 0.2\n"
            f"SizeMax = {sz}\n\n"
            "[Stylus]\n"
            f"Disable = {'false' if self.var_stylus.get() else 'true'}\n"
        )
        cmd = (
            f"printf %s {shlex.quote(conf)} > /etc/iptsd.conf && "
            "for u in $(systemctl list-units --type=service --all --no-legend 'iptsd*' | awk '{print $1}'); do systemctl restart \"$u\"; done"
        )
        self.run_admin(cmd, "Touch-Einstellungen übernommen!")

    def apply_cpu_max(self):
        pct = self.var_cpu_max.get()
        cmd = f"echo {pct} > /sys/devices/system/cpu/intel_pstate/max_perf_pct"
        self.run_admin(cmd, f"Maximale CPU-Leistung auf {pct}% gesetzt!")

    def apply_auto_cool(self):
        en = "true" if self.var_auto_cool.get() else "false"
        tc = self.var_auto_cool_temp.get()
        cmd = f"bash /home/oparchy/.local/bin/install-auto-cool.sh {en} {tc} balanced"
        self.run_admin(cmd, f"Auto-Kühlung ({'AN ab ' + str(tc) + ' °C' if en == 'true' else 'AUS'}) gespeichert!")

    def run_toggle(self, args):
        self.var_msg.set("Schalte Option um...")
        tog_bin = os.path.expanduser("~/.local/bin/surface-power-toggles")

        def worker():
            p = subprocess.run(
                [tog_bin, *args],
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
            )
            msg = (p.stdout or p.stderr or "Fertig").strip().splitlines()[-1]
            self.after(0, lambda: (self.var_msg.set(msg[:85]), self.refresh_status()))

        threading.Thread(target=worker, daemon=True).start()

    def run_admin(self, shell_cmd, ok_msg):
        self.var_msg.set("Führe Aktion aus (Passwortabfrage)...")

        def worker():
            p = subprocess.run(["pkexec", "bash", "-c", shell_cmd], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            if p.returncode == 0:
                self.after(0, lambda: (self.var_msg.set(ok_msg), self.refresh_status()))
            else:
                err = (p.stderr or p.stdout or "Abgebrochen").strip().splitlines()[-1]
                self.after(0, lambda: self.var_msg.set(f"Fehler: {err[:70]}"))

        threading.Thread(target=worker, daemon=True).start()

    def refresh_status(self):
        st = collect_status()
        lim = self.var_charge_limit.get()
        limit_hit = self.var_charge_alert.get() and st["ac_online"] and st["bat_pct"] >= lim
        if limit_hit:
            st["issues"].append(f"Ladeziel erreicht ({st['bat_pct']}% / Ziel {lim}%)")
        n_iss = len(st["issues"])
        if st["touch_ok"] and n_iss == 0:
            self.lbl_badge.config(text="ALLES OK", fg=GREEN)
        elif st["touch_ok"]:
            self.lbl_badge.config(text=f"TOUCH OK · ! {n_iss}", fg=YELLOW)
        else:
            self.lbl_badge.config(text="PRÜFEN", fg=RED)

        turbo_txt = "Turbo AN" if st["turbo_on"] else "Turbo AUS"
        ac_txt = "Netzteil" if st["ac_online"] else "Akku"
        freq_mhz = st.get("cpu_freq_mhz", 0)
        freq_txt = f"{freq_mhz / 1000:.2f} GHz" if freq_mhz >= 1000 else (f"{freq_mhz} MHz" if freq_mhz > 0 else "—")
        cores = st.get("cpu_cores", 0)
        threads = st.get("cpu_threads", 0)
        cores_txt = f"{cores} Kerne / {threads} Threads" if (cores and threads and cores != threads) else f"{cores or threads} Kerne"
        core_freqs = st.get("cpu_core_freqs", [])
        cf_txt = " · ".join(f"{m / 1000:.1f}" for m in core_freqs) + " GHz" if core_freqs else "—"
        self.lbl_sub.config(text=f"{st['temp_c']} °C · CPU {st['cpu_pct']}% ({freq_txt}) · {st['bat_pct']}% ({ac_txt})")
        self.lbl_cpu_live.config(
            text=f"Auslastung: {st['cpu_pct']}% · Temp: {st['temp_c']} °C · Takt: {freq_txt}\nKerne: {cores_txt} · Kerntakte: {cf_txt}\nProfil: {st['profile']} ({turbo_txt})"
        )

        self.pb_bat["value"] = st["bat_pct"]
        self.lbl_bat_top.config(
            text=f"{st['bat_pct']}% · {ac_txt}",
            fg=RED if (not st["ac_online"] and st["bat_pct"] <= 20) else (YELLOW if limit_hit else GREEN)
        )
        self.lbl_bat_info.config(
            text=f"Status: {st['bat_status']} · {st['power_w']} W · Gesundheit: {st['bat_health']}% · {st['bat_cycles']} Zyklen"
        )
        self.card_bat.config(highlightbackground=YELLOW if limit_hit else BORDER)

        bt_txt = ", ".join(st["bt_devs"]) if st["bt_devs"] else "Keines"
        usb_txt = ", ".join(st["usb_disks"]) if st["usb_disks"] else "Keine"
        self.lbl_conn.config(text=f"WLAN: {st['wifi_ssid'] or 'Verbunden'}\nBluetooth: {bt_txt}\nUSB-Speicher: {usb_txt}")

        togs = st.get("toggles", {})
        v_on = bool(togs.get("voice"))
        m_on = bool(togs.get("mic_viz"))
        c_on = bool(togs.get("chrome_saver"))
        self.btn_tog_voice.config(
            text=f"Voicebind: {'AN' if v_on else 'AUS'}",
            bg="#15803D" if v_on else "#22304A",
        )
        self.btn_tog_mic.config(
            text=f"Mic-Visualizer: {'AN' if m_on else 'AUS'}",
            bg="#15803D" if m_on else "#22304A",
        )
        self.btn_tog_chrome.config(
            text=f"Chrome Kein Preload/Autoplay: {'AN' if c_on else 'AUS'}",
            bg="#15803D" if c_on else "#78350F",
        )

        if n_iss > 0:
            self.card_issues.config(highlightbackground=YELLOW)
            self.lbl_issues_hdr.config(text=f"ERKANNTE PROBLEME ({n_iss})", fg=YELLOW)
            self.lbl_issues.config(text="\n".join(f"• {x}" for x in st["issues"]), fg=FG)
        else:
            self.card_issues.config(highlightbackground=GREEN)
            self.lbl_issues_hdr.config(text="STATUS: ALLES OK", fg=GREEN)
            self.lbl_issues.config(text="• Touch, Kernel, WLAN, Bluetooth & Kühlung sind optimal eingerichtet.", fg=GREEN)

        self.after(5000, self.refresh_status)


if __name__ == "__main__":
    SurfaceWidgetApp().mainloop()
