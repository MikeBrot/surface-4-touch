# Surface 4 Touch (Omarchy / Arch Linux + Omalauncher)

All-in-One Touchscreen-Steuerung, System-Optimierung, Desktop-Widget und Omalauncher-Homescreen-Widget für das Microsoft Surface Pro 4 (Intel IPTS / iTouch) unter Omarchy / Arch Linux.

## Funktionen

### Omalauncher Homescreen-Widget (`omalauncher/surface-touch.owl`)
- **Live-Kachel & Problem-Übersicht:** Zeigt Touch-Status, CPU-Temperatur, Akkustand, erkannte Probleme und Installations-Status aller Fixes & Dienste auf einen Blick.
- **Supermenü:** Spiegelt das deutsche Omarchy `Super+Space` Menü inkl. Live-Suche, Live-Vorschau und direkter Synchronisation mit dem Menü auf dem Surface.
- **Pad & Game:** Virtuelles Touchpad (mit AN/AUS-Schalter, 2x/4x/6x Tempo, Klick/Scroll, Tastatur- & Prompt-Eingabe) sowie Gaming-Controller (Aim-Pad + WASD/Aktionen).
- **Files (SFTP) & Term:** Integrierter Dateibrowser mit Speicherbalken, USB-Schnellzugriff, Datei-Transfer Handy ↔ Surface sowie eingebettete SSH-Konsole.
- **KI-Agent Prompt:** Direktes Senden von Prompts an `agy`, `claude` oder `opencode` auf dem Surface.
- **Touch-Fokus & Profile:** Presets (*Finger grob*, *Fokus*, *Standard*, *Sensibel*) sowie Schieberegler für `iptsd` (Anti-Wackel, Fingerspitzen-Filter, Schwellenwerte, Handballen- & Stift-Sperre).
- **CPU, Kühlung & Akku:** Leistungsprofile, Intel Turbo Boost, `max_perf_pct` Prozent-Limit, CPU-Governor (`powersave`/`performance`), automatische Temperatur- & Governor-Regelung (`surface-auto-cool`), Akku-Gesundheit, Zyklen und Ladelimit-Warnung.
- **WLAN, Bluetooth & USB:** Marvell WLAN/BT-Fix, Standby-Wake-Hook, Bluetooth-Audio Anti-Stottern (PipeWire/WirePlumber Puffer + Dienst-Priorität), USB-Auswurf und WLAN/USB-Tethering-Umschaltung.

### Surface Desktop-Widget & Omarchy Tray-Plugin (`desktop/`)
- `desktop/surface-touch-widget.py` – Frei skalierbares Desktop-Kontrollzentrum für Hyprland/Omarchy mit Touch-, CPU-, Akku- und Menü-Steuerung.
- `desktop/omarchy-plugin/` – Natives Omarchy Bar-Tray-Icon zum Ein-/Ausblenden des Widgets.
- `desktop/surface-input-daemon.py` – Eingabe-Daemon für Touchpad-, Tastatur- und Gamepad-Steuerung.

### Skripte (`scripts/`)
- `scripts/fix-surface-touch.sh` – Interaktive Touchscreen-Reparatur (`linux-surface`, `iptsd`, Bootloader, WLAN-Monitor auf Port 8799).
- `scripts/surface-boot-default.sh` – Setzt `linux-surface` als Standard-Eintrag in Limine (Omarchy-Standard bleibt wählbar).
- `scripts/install-auto-cool.sh` – Installiert den `surface-auto-cool` Systemdienst für automatische Temperatur- und Governor-Regelung.
- `scripts/surface-bt-audio-fix.sh` & `scripts/surface-audio-priority.sh` – Vergrößert PipeWire/Bluetooth-Audiopuffer und priorisiert Audio dauerhaft gegen Stottern.
- `scripts/surface-diag.sh`, `scripts/surface-remote.py`, `scripts/surface-omarchy-menu.py`, `scripts/surface-omarchy-action.sh`, `scripts/surface-ls.py`, `scripts/surface-transfer.sh`, `scripts/surface-ask-agent.sh`, `scripts/surface-find-usb.py`, `scripts/surface-ssh-shell.sh` – Hilfsskripte für das Omalauncher-Widget (`/usr/local/bin/`).
- `scripts/surface-ssh-einrichten.sh` & `scripts/surface-port-freigeben.sh` – SSH- und Firewall-Setup (`ufw`).

## Schnellstart

### 1. Auf dem Surface Pro 4 (Omarchy / Arch Linux)

```bash
git clone https://github.com/MikeBrot/surface-4-touch.git
cd surface-4-touch
bash scripts/fix-surface-touch.sh
```

Im Menü `1` wählen (oder `bash scripts/fix-surface-touch.sh --auto`), danach neu starten und im Boot-Menü `linux-surface` wählen. Optional danach `sudo bash scripts/surface-boot-default.sh` ausführen.

### 2. Auf dem Handy (Omalauncher)

`omalauncher/surface-touch.owl` nach `~/.config/omalauncher/widgets/` kopieren und die Hilfsskripte aus `scripts/` ausführbar nach `/usr/local/bin/` legen (ohne Dateiendung). Anschließend im Widget unter **IP / Benutzer ändern** die LAN-IP und den Benutzernamen des Surface eintragen.

## Lizenz

MIT
