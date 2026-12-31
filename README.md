# Surface 4 Touch – All-in-One Toolkit (Omarchy / Arch Linux + Omalauncher)

Komplettes All-in-One Paket für das **Microsoft Surface Pro 4** unter **Omarchy / Arch Linux**: Touchscreen-Reparatur, Boot-Standard, Marvell WLAN/Bluetooth- & Standby-Fix, Bluetooth-Audio Anti-Stottern, CPU-Kühlung & Auto-Governor, Desktop-Kontrollzentrum mit Omarchy Tray-Icon sowie Fernsteuerung per **Omalauncher** vom Smartphone.

> **Dokumentation:**
> - **Bedienungsanleitung (Einrichtung & alle Funktionen):** [`docs/BEDIENUNGSANLEITUNG.md`](docs/BEDIENUNGSANLEITUNG.md)
> - **Alle Problemlösungen & Hintergründe:** [`docs/PROBLEMLOESUNGEN.md`](docs/PROBLEMLOESUNGEN.md)

## Schnellstart (All-in-One)

### 1. Auf dem Surface Pro 4 (Omarchy / Arch Linux)

```bash
git clone https://github.com/MikeBrot/surface-4-touch.git
cd surface-4-touch
bash install-surface.sh
```

Für die vollautomatische Einrichtung aller Fixes auf einmal:

```bash
bash install-surface.sh --all
```

Danach einmal neu starten – der `linux-surface` Kernel bootet automatisch (der normale Omarchy-Kernel bleibt als Auswahl im Limine-Menü erhalten).

### 2. Auf dem Smartphone – Eigenständige Android-APK (ohne Omalauncher)

Die fertig signierte Android-App **`Surface4Touch-v2.1.10.apk`** steht direkt unter **[GitHub Releases](https://github.com/MikeBrot/surface-4-touch/releases)** zum Download bereit (automatisch gebaut aus `android/` per GitHub Actions). Nach der Installation im Tab **Status → Verbindung** einfach **WLAN Suchen** (findet sowohl Surface-Monitor auf Port 8799 als auch frische Omarchy/Linux SSH-Geräte auf Port 22), **USB-Tether** oder **ADB-Kabel** nutzen (mit automatischer Erkennung beim Anstecken eines USB-Kabels sowie integriertem ADB Pair/Connect) und unter **SSH / Login ändern** Benutzername und Passwort oder SSH-Schlüssel eintragen.

### 3. Auf dem Smartphone (Omalauncher-Widget)

```bash
git clone https://github.com/MikeBrot/surface-4-touch.git
cd surface-4-touch
bash install-phone.sh
```

Danach das Widget **Surface Touch** auf dem Homescreen öffnen und ganz unten unter **IP / Benutzer ändern** die LAN-IP und den Benutzernamen des Surface eintragen.

## Enthaltene Lösungen & Komponenten

- **Dokumentation (`docs/PROBLEMLOESUNGEN.md`)** – Vollständige Übersicht aller Surface Pro 4 Probleme unter Omarchy/Linux (Touch/IPTS, Limine-Boot, Touch-Fokus, Marvell WLAN/BT & Standby-Wake, Bluetooth-Audio Stottern, CPU-Hitze/Throttling/Governor, Akku-Ladelimit, Touchpad-Backlog, Supermenü-Sync).
- **All-in-One Installer** – `install-surface.sh` (für das Surface Pro 4) und `install-phone.sh` (für Omalauncher).
- **Omalauncher Homescreen-Widget (`omalauncher/surface-touch.owl`)** – Live-Kachel, Problem- & Installations-Übersicht, echtes deutsches Omarchy **Supermenü** mit Live-Sync & Vorschau, **Pad** & **Game** Controller, **Files** (SFTP-Dateibrowser + Speicher + USB), **Term** (SSH), **KI-Agent Prompt** (`agy`/`claude`/`opencode`), Touch-Profile, CPU-Kühlung, Akku-Monitor und WLAN/USB-Tethering.
- **Surface Desktop-Widget & Omarchy Tray-Plugin (`desktop/`)** – Frei skalierbares Kontrollzentrum (`desktop/surface-touch-widget.py`), natives Bar-Tray-Icon (`desktop/omarchy-plugin/`), Input-Daemon (`desktop/surface-input-daemon.py`) und Systemd-User-Units (`desktop/systemd/`).
- **Einzel-Skripte (`scripts/`)**:
  - `fix-surface-touch.sh` – `linux-surface` Kernel, `iptsd`, Bootloader & WLAN-Status-Monitor (Port 8799)
  - `surface-boot-default.sh` – `linux-surface` als Limine-Standard setzen
  - `surface-marvell-wake-fix.sh` – Marvell WLAN/BT Kernel-Optionen, NetworkManager & Standby-Wake-Hook
  - `surface-bt-audio-fix.sh` & `surface-audio-priority.sh` – PipeWire/WirePlumber Puffer & Audio-Priorisierung gegen Stottern
  - `install-auto-cool.sh` – Automatische CPU-Kühlung (Turbo/Profil) & optionaler Auto-Governor
  - `surface-power-toggles.py` – Ein/Aus-Schalter für Voicebind/Whisper, Mikrofon-Visualizer und Chrome-Sparmodus (kein Tab-Preloading & kein Autoplay), auch direkt im Desktop-Widget integriert
  - `optimize-jev-voice.sh` – Optimiert `jev-voice.service` / Whisper für das Surface Pro 4 (Push-to-Talk statt Always-On, `-t 2`, `Nice=15`, `CPUQuota=120%`, `MemoryHigh=350M`)
  - `surface-ssh-einrichten.sh` & `surface-port-freigeben.sh` – SSH- und `ufw`-Firewall-Einrichtung
  - `surface-diag.sh`, `surface-remote.py`, `surface-omarchy-menu.py`, `surface-omarchy-action.sh`, `surface-ls.py`, `surface-transfer.sh`, `surface-ask-agent.sh`, `surface-find-usb.py`, `surface-ssh-shell.sh` – Hilfsskripte für Omalauncher

## Lizenz

MIT
