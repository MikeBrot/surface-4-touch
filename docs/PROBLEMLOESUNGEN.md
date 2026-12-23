# Surface Pro 4 unter Omarchy / Arch Linux – Alle Problemlösungen

Dieses Dokument fasst alle Hardware-, Kernel-, Audio-, Netzwerk-, CPU- und Bedienungsprobleme zusammen, die beim Betrieb eines **Microsoft Surface Pro 4** mit **Omarchy (Arch Linux + Hyprland)** und der Fernsteuerung über **Omalauncher** gelöst wurden – jeweils mit Ursache, dauerhafter Lösung und passendem Skript aus diesem Repository.

---

## 1. Touchscreen & Stift funktionieren nicht (Intel IPTS / iTouch)

**Problem:**
Nach der Standard-Installation von Omarchy reagiert weder der Touchscreen noch der Surface Pen.

**Ursache:**
Der Standard-Omarchy-Kernel enthält nicht die speziellen `linux-surface` Patches für Intel IPTS (Precise Touch & Stylus) und es fehlt der Userspace-Daemon `iptsd`.

**Lösung:**
1. Offizielles `linux-surface` Arch-Repository einrichten und `linux-surface`, `linux-surface-headers` sowie `iptsd` installieren.
2. Bootloader (Limine oder GRUB) aktualisieren und in `linux-surface` neu starten.
3. `iptsd` Dienst aktivieren und laufend halten.

**Skript:** `scripts/fix-surface-touch.sh` (interaktiv oder `--auto`)

---

## 2. Standard-Boot in `linux-surface` & Boot-Probleme mit Limine

**Problem:**
Nach einem Neustart startet automatisch wieder der normale Omarchy-Kernel statt `linux-surface`, oder nach Kernel-Updates hängt der Boot / man muss jedes Mal manuell auswählen.

**Ursache:**
In `/etc/default/limine` steht `linux-omarchy` vor `linux-surface`, und bei `timeout: 0` wird das Boot-Menü gar nicht angezeigt. Außerdem kann bei aktivierter Festplattenverschlüsselung (LUKS) ein vergessenes/verzögertes Passwort oder ein veralteter Initramfs-Eintrag wie eine Bootschleife wirken.

**Lösung:**
- `BOOT_ORDER` in `/etc/default/limine` so setzen, dass `linux-surface` zuerst bootet, `linux-omarchy` aber als sicheres Fallback direkt im Menü bleibt:
  ```bash
  BOOT_ORDER="linux-surface, linux-surface-*, linux-omarchy, linux-omarchy-*, *, *fallback, Snapshots"
  ```
- `limine-update` ausführen und sicherstellen, dass `timeout` in `/boot/limine.conf` mindestens `3` Sekunden beträgt.

**Skript:** `scripts/surface-boot-default.sh` (mit `sudo` ausführen)

---

## 3. Ungenaue Fingereingabe / Wackeln statt Klick (Touch-Fokus)

**Problem:**
Mit den Fingern werden kurze Tipper oft als Wischbewegung oder gar nicht erkannt, während das Panel für den Stift deutlich präziser abgestimmt ist.

**Ursache:**
Die Standardwerte in `/etc/iptsd.conf` haben eine sehr kleine `PositionThresholdMin` (Anti-Wackel-Schwelle) und restriktive Werte für Kontaktgröße und Aktivierungsschwelle.

**Lösung:**
Feinabstimmung von `/etc/iptsd.conf` mit passenden Profilen (und anschließendem Neustart aller `iptsd*` Dienste):
- **Finger (grob):** `ActivationThreshold = 18`, `DeactivationThreshold = 14`, `PositionThresholdMin = 0.25`, `SizeMax = 2.8`, `Overshoot = 1.0` – flächige Fingertipper werden sicher als Klick erkannt.
- **Fokus (präzise):** `ActivationThreshold = 26`, `DeactivationThreshold = 20`, `PositionThresholdMin = 0.14`, `SizeMax = 1.5`, `Overshoot = 0.3`.
- **Handballen- & Stift-Sperre:** `DisableOnPalm = true`, `DisableOnStylus = true`.

**Steuerung:** Direkt im Omalauncher-Widget (`omalauncher/surface-touch.owl`) oder Desktop-Widget (`desktop/surface-touch-widget.py`).

---

## 4. Marvell WLAN-Abbrüche, Bluetooth-Ausfälle & Hänger nach Standby

**Problem:**
Das berüchtigte Marvell Avastar WLAN/Bluetooth-Kombimodul im Surface Pro 4 verliert regelmäßig die Verbindung, Bluetooth friert ein oder Touch/WLAN/BT funktionieren nach dem Aufwachen aus dem Standby nicht mehr.

**Ursache:**
- `mwifiex` Deep-Sleep (`auto_ds`) und MAC-Randomisierung beim Scannen bringen den Marvell-Chip aus dem Tritt.
- USB-Autosuspend schaltet den Bluetooth-Adapter (`btusb`) mitten im Betrieb ab.
- WLAN-Stromsparmodus (`power_save on`) verursacht Aussetzer und hohe Latenzen.
- Nach Suspend/Resume brauchen `wlp1s0`, `bluetooth` und `iptsd` einen sauberen Reset.

**Lösung:**
1. `/etc/modprobe.d/surface-marvell.conf`:
   ```ini
   options mwifiex disable_auto_ds=1
   options btusb enable_autosuspend=n
   ```
2. `/etc/NetworkManager/conf.d/90-surface-marvell.conf`:
   ```ini
   [device]
   wifi.scan-rand-mac-address=no
   ```
3. WLAN PowerSave deaktivieren: `sudo iw dev wlp1s0 set power_save off`
4. Resume-Hook unter `/usr/lib/systemd/system-sleep/surface-resume.sh`, der nach dem Aufwachen (`post`) WLAN PowerSave abschaltet, Bluetooth über `rfkill` + `systemctl restart bluetooth` sauber zurücksetzt und alle `iptsd*` Dienste neu startet.

**Skript:** `scripts/surface-marvell-wake-fix.sh`

---

## 5. Bluetooth-Audio stottert / knistert beim Surfen oder unter CPU-Last

**Problem:**
Bluetooth-Kopfhörer oder -Lautsprecher stottern und brechen ab, besonders wenn Chrome oder Hintergrunddienste gleichzeitig CPU-Last erzeugen.

**Ursache:**
- Zu kleine Standard-Audiopuffer in PipeWire / PipeWire-Pulse / WirePlumber (hunderte XRUN/Buffer-Fehler bei Lastspitzen).
- Hintergrund-Spracherkennung / Visualizer (`stt_server.py`, `whisper-server`, `mic-spectrum.py`) konkurrieren mit voller Priorität um die CPU des Dual-Core/Quad-Thread Surface Pro 4.

**Lösung:**
1. Größere, stabile Puffer in PipeWire (`51-surface-smooth-audio.conf`, Quantum 1024–4096, Default 2048), PipeWire-Pulse (`51-surface-pulse-buffer.conf`) und WirePlumber (`51-bluez-smooth.conf` mit `node.latency = "2048/48000"` und `session.suspend-timeout-seconds = 0`).
2. User-Systemd-Timer (`surface-audio-priority.timer` alle 30 Sekunden), der Hintergrund-STT und Visualizer automatisch per `renice -n 15` und `ionice -c 3` auf niedrige Priorität setzt.
3. PipeWire/WirePlumber neu starten und aktive Bluetooth-Geräte samt Lautstärke automatisch wiederverbinden.

**Skripte & Units:**
- `scripts/surface-bt-audio-fix.sh`
- `scripts/surface-audio-priority.sh`
- `desktop/systemd/surface-audio-priority.service` & `desktop/systemd/surface-audio-priority.timer`

---

## 6. CPU-Überhitzung, Throttling, 400-MHz-Hänger & Lüfterlärm

**Problem:**
Das dünne Gehäuse des Surface Pro 4 wird unter Last schnell heiß (über 68–80 °C), was starkes Throttling und langfristig das bekannte Surface-Pro-4-Bildschirmflackern begünstigen kann.

**Ursache:**
Intel Turbo Boost und hohe Dauertakte treiben Temperatur und Leistungsaufnahme nach oben. Zusätzliche Tools wie `throttled` oder `auto-cpufreq` beißen sich unter Omarchy jedoch mit dem bereits aktiven `thermald` (adaptive mode) und `power-profiles-daemon`.

**Lösung:**
- `thermald` aktiv lassen (kein `throttled` parallel installieren).
- Direkte Steuerung über `powerprofilesctl` (`power-saver`, `balanced`, `performance`), Intel P-State Turbo-Schalter (`/sys/devices/system/cpu/intel_pstate/no_turbo`) und Prozent-Limit (`/sys/devices/system/cpu/intel_pstate/max_perf_pct`, 30–100 %).
- Eigener, Omarchy-kompatibler Systemd-Dienst `surface-auto-cool`:
  - Schaltet ab konfigurierbarer Zieltemperatur (z. B. 75 °C) automatisch Turbo aus und wechselt in den Kühl-Modus.
  - Optionaler **Auto-Governor** (`AUTO_GOV=true`): Schaltet ähnlich wie `auto-cpufreq` je nach Netzteil/Akku, CPU-Last und Temperatur zwischen `powersave` (`balance_power`) und `performance` (`balance_performance`), ohne Konflikt mit Omarchy.

**Skript:** `scripts/install-auto-cool.sh`

---

## 7. Akku-Ladelimit beim Surface Pro 4 (Hardware-Besonderheit)

**Problem:**
Gewünscht war ein echtes Software-Ladelimit (z. B. bei 80 % Ladung stoppen bzw. auf 80 % halten), ohne das Netzteil abzuziehen.

**Ursache (Hardware-Limit):**
Der Ladechip des Surface Pro 4 unterstützt per Linux-Software kein freies Ladelimit (anders als neuere Surface-Generationen mit SAM Battery Limit). Nur im UEFI gibt es einen festen Kiosk-Modus bei 50 %.

**Lösung:**
- Live-Anzeige von Akkustand, Ladeleistung in Watt, Akku-Gesundheit (Design vs. tatsächliche Kapazität) und Ladezyklen in beiden Widgets.
- Frei einstellbare **Ladeziel-Benachrichtigung** (50–100 %, standardmäßig deaktivierbar), die optional auf dem Handy meldet, wenn das Ziel erreicht ist.

---

## 8. Fernsteuerung vom Handy: Nachlaufendes Touchpad & Omarchy-Menü

**Probleme:**
1. Beim schnellen Wischen auf dem Handy-Touchpad stauten sich Mausbefehle in einer Warteschlange auf und der Cursor lief nach dem Loslassen weiter.
2. Das Omarchy `Super+Space` Menü war auf dem Tablet per Finger schwer direkt erreichbar.

**Lösungen:**
1. **Anti-Backlog-Sperre:** `omalauncher/surface-touch.owl` akkumuliert Delta-Bewegungen (`padAccX`/`padAccY`) und hält maximal **eine** aktive Bewegung gleichzeitig im Flug (`padSending` + `on moveResp`), plus einen AN/AUS-Schalter und `release_all` Notstopp.
2. **Supermenü Live-Sync:** Der Reiter *Supermenü* liest den echten deutschen Omarchy-Menübaum (`scripts/surface-omarchy-menu.py`) mit Suche und Live-Screenshot aus und öffnet/navigiert synchron das echte Omarchy-Menü auf dem Surface (`scripts/surface-omarchy-action.sh`).
3. **Tablet-Bedienung auf dem Surface:** Frei skalierbares Desktop-Widget (`desktop/surface-touch-widget.py`) mit großen `SUPER`- und `SUPER+SPACE`-Tasten, Menü-Tab sowie eigenem Omarchy Bar-Tray-Icon (`desktop/omarchy-plugin/`).
4. **SFTP-Dateibrowser, USB-Tethering & KI-Agenten:** Direkter Dateiaustausch (`scripts/surface-ls.py`, `scripts/surface-transfer.sh`), automatische Surface-Suche über USB-Tethering (`scripts/surface-find-usb.py`), eingebettete SSH-Shell und direktes Senden von Prompts an `agy`, `claude` oder `opencode` (`scripts/surface-ask-agent.sh`).

---

## 9. Live-Diagnose & Installations-Übersicht

Damit man jederzeit sofort sieht, welche Fixes aktiv sind und was noch offen ist, fragt `scripts/surface-diag.sh` über eine multiplexte SSH-Verbindung alle Zustände in unter einer Sekunde als JSON ab:
- Kernel (`linux-surface`), `iptsd`, Touchscreen-Gerät
- Limine Boot-Standard
- Marvell-Fix, Wake-Hook, WLAN PowerSave
- Bluetooth-Dienst & Bluetooth-Audio Anti-Stottern (PipeWire + Priority-Timer)
- `thermald`, CPU-Temperatur, Turbo, Profil, Governor, Auto-Kühlung & Auto-Governor
- Akku, Netzteil, Watt, Gesundheit, Zyklen, WLAN-SSID, verbundene Bluetooth-Geräte und USB-Laufwerke
