# Surface 4 Touch (Omarchy / Arch Linux + Omalauncher)

All-in-One Touchscreen-Reparatur, Einstellungsmenü, WLAN-Status-Monitor und Omalauncher-App für das Microsoft Surface Pro 4 (Intel IPTS / iTouch) unter Omarchy / Arch Linux.

## Inhalt

- `scripts/fix-surface-touch.sh` – Interaktives Haupt- & Einstellungsmenü (sowie `--auto` Modus):
  - Richtet das offizielle `linux-surface` Arch-Repository ein
  - Installiert `linux-surface`, `linux-surface-headers` und `iptsd` (kompatibel mit Omarchy-Hooks)
  - Aktualisiert den Limine- oder GRUB-Bootloader automatisch
  - Konfiguriert `/etc/iptsd.conf` (Handballenerkennung, Stift-Modus, Touch-Empfindlichkeit)
  - Installiert einen schreibgeschützten WLAN-Status-Monitor (`surface-touch-monitor.service`, Port 8799) inkl. `ufw`-Freigabe
- `scripts/surface-ssh-einrichten.sh` – Aktiviert `sshd` im lokalen WLAN (`ufw`) und hinterlegt optional einen SSH-Public-Key
- `scripts/surface-port-freigeben.sh` – Öffnet Port 8799 in `ufw` für den WLAN-Status-Monitor
- `omalauncher/surface-touch.owl` – Omalauncher-App für Android zur Live-Überwachung von Kernel, `iptsd` und Touch-Geräten sowie direkter SSH-Steuerung

## Schnellstart

### 1. Auf dem Surface Pro 4 (Omarchy / Arch Linux)

```bash
git clone https://github.com/MikeBrot/surface-4-touch.git
cd surface-4-touch
bash scripts/fix-surface-touch.sh
```

Im Menü `1` wählen (oder direkt `bash scripts/fix-surface-touch.sh --auto`), danach neu starten und im Boot-Menü `linux-surface` auswählen.

### 2. Auf dem Handy (Omalauncher)

Die Datei `omalauncher/surface-touch.owl` nach `~/.config/omalauncher/widgets/` kopieren, die App **Surface Touch** im App-Drawer öffnen und unter **IP / Benutzer ändern** die LAN-IP und den Benutzernamen des Surface eintragen.

## Lizenz

MIT
