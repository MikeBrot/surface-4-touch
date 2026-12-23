# Bedienungsanleitung – Surface 4 Touch

Diese Anleitung erklärt Schritt für Schritt die Einrichtung und Bedienung aller Funktionen auf dem **Microsoft Surface Pro 4** (Omarchy / Arch Linux) und auf dem **Smartphone** (Omalauncher).

---

## 1. Einrichtung Schritt für Schritt

### Schritt A: Auf dem Surface Pro 4
1. Terminal öffnen und das Repository klonen:
   ```bash
   git clone https://github.com/MikeBrot/surface-4-touch.git
   cd surface-4-touch
   ```
2. Den All-in-One Installer starten:
   ```bash
   bash install-surface.sh
   ```
   - Option **1** installiert alle Fixes (Touchscreen/Kernel, Limine Boot-Standard, Marvell WLAN/BT & Wake-Fix, Bluetooth-Audio Anti-Stottern, Auto-Kühlung & Auto-Governor, Desktop-Widget, Omarchy Tray-Icon und Input-Daemon) in einem Durchgang.
   - Alternativ lassen sich einzelne Punkte über die Ziffern **2 bis 8** gezielt ausführen, oder vollautomatisch mit `bash install-surface.sh --all`.
3. Für die Steuerung vom Handy einmal Option **8** (SSH & Port 8799) ausführen.
4. Surface einmal **neu starten**. Durch den Boot-Standard startet automatisch `linux-surface` (der normale Omarchy-Kernel bleibt im Limine-Menü als Ausweichoption erhalten).

### Schritt B: Auf dem Smartphone (Omalauncher)
1. Im Omalauncher-Terminal ausführen:
   ```bash
   git clone https://github.com/MikeBrot/surface-4-touch.git
   cd surface-4-touch
   bash install-phone.sh
   ```
2. Falls noch kein SSH-Schlüssel für das Surface existiert, einmalig einen Schlüssel erzeugen und aufs Surface kopieren:
   ```bash
   ssh-keygen -t ed25519 -f /root/.ssh/surface_ed25519 -N ""
   ssh-copy-id -i /root/.ssh/surface_ed25519.pub <benutzer>@<surface-ip>
   ```
3. Auf dem Homescreen erscheint die Kachel **Surface Touch**. Drauftippen, im Tab **Status** ganz nach unten zu **Verbindung** scrollen, auf **IP / Benutzer ändern** tippen und LAN-IP sowie Linux-Benutzernamen des Surface speichern.

---

## 2. Bedienung auf dem Smartphone (Omalauncher)

### Homescreen-Kachel
- Zeigt oben rechts **OK** (grün), **! Anzahl** (gelb bei offenen Punkten) oder **OFF** (rot, Surface nicht erreichbar).
- Zeigt in der Mitte den Touch-Status (**TOUCH OK**, **PRÜFEN** oder **OFFLINE**) sowie live **CPU-Temperatur** und **Akkustand**.
- Ein Tipp auf die Kachel öffnet das Vollbild-Kontrollzentrum mit 6 Reitern.

### Reiter 1: Status
Der Hauptbereich für Diagnose, Steuerung und Wartung:
- **Erkannte Probleme:** Meldet sofort, falls Kernel, `iptsd`, Touchscreen, `thermald`, Bluetooth, Marvell/Wake-Fix, WLAN-PowerSave, hohe CPU-Temperatur oder niedriger Akku Aufmerksamkeit brauchen.
- **Installierte Fixes & Dienste:** Zeigt mit grünem Haken (**✓**) oder offenem Kreis (**○**), welche Optimierungen aktiv installiert sind.
- **Surface KI-Agent Prompt:** Wähle **Antigravity (`agy`)**, **Claude** oder **OpenCode**, gib einen Prompt ein und tippe auf **An Agent senden** – oder öffne direkt mit **Chat öffnen** eine interaktive Sitzung auf dem Surface.
- **Akku & Ladekontrolle:** Zeigt Akkustand, Netzteil/Akku-Betrieb, aktuelle Leistung in Watt, Akku-Gesundheit und Ladezyklen. Mit dem Regler und dem Schalter **Lade-Warnung** erhältst du eine Handy-Benachrichtigung, sobald dein Zielprozent erreicht ist.
- **Touch-Fokus & Einstellungen:**
  - Vier Schnellprofile: **Finger (grob)** (ideal für entspannte Fingerbedienung ohne versehentliches Wischen), **Fokus (präzise)**, **Standard** und **Sensibel**.
  - Feineinstellung über Schieberegler für Anti-Wackel-Stabilisierung, Fingerspitzen-Größe, Aktivierung, Loslass-Schwelle und Rand-Toleranz sowie Schalter für Handballen-Sperre, Stift-Sperre, Touch und Stift.
  - Nach dem Einstellen auf **Auf Surface anwenden** tippen – die Werte werden sofort in `/etc/iptsd.conf` geschrieben und `iptsd` neu gestartet.
- **Prozessor & Überhitzungsschutz:**
  - Direkt-Profile: **Kühl (Turbo aus)**, **Ausgewogen**, **Leistung** und **Temp prüfen**.
  - **Max. CPU-Leistung:** Begrenzt den Intel-Prozessor per Prozent-Regler (30–100 %) über Intel P-State.
  - **Governor & Auto-Regelung:** Direktes Umschalten zwischen `powersave` und `performance` sowie Schalter für **Auto-Kühl** (ab gewählter Temperatur in °C) und **Auto-Gov** (automatischer Wechsel nach Akku/Netzteil, Last und Temperatur). Mit **Auto-Regelung installieren / aktualisieren** dauerhaft aktivieren.
- **Verbindungen (WLAN, Bluetooth & USB):**
  - Zeigt verbundenes WLAN, gekoppelte Bluetooth-Geräte und angeschlossene USB-Laufwerke.
  - Knöpfe für **USB-Geräte**, **USB auswerfen**, **Marvell & Wake-Fix**, **Bluetooth Reset**, **BT-Audio Anti-Stottern**, **WLAN PowerSave aus** und **Ruhezustand (Hibernate)**.
- **Surface Fernsteuerung (SSH):**
  - **Touch reparieren**, **iptsd Neustart**, **Boot: Surface** (Limine-Standard), **Surface Shell** und **Neustart**.
- **Verbindung (WLAN-Suche, USB-Tethering & ADB-Kabel):**
  - **WLAN Suchen:** Scannt das lokale WLAN automatisch nach dem Surface-Monitor (Port 8799) **und** nach offenen Omarchy-/Linux-SSH-Geräten (Port 22), zeigt alle gefundenen Geräte als Auswahlliste und verbindet sich direkt mit dem besten Treffer.
  - **USB-Tether:** Verbindet per USB-Kabel über das Handy-USB-Tethering (inkl. Schnellknopf für die Android-Tethering-Einstellungen).
  - **ADB-Kabel & Auto bei Kabel:** Nutzt den automatischen `surface-adb-bridge` Tunnel auf dem Surface (`127.0.0.1:2222` / `8799`), erkennt ein eingestecktes USB-Kabel automatisch und bietet zusätzlich **ADB Pair** (IP:Port + 6-stelliger Code) und **ADB Connect** für WLAN-Debugging.

### Reiter 2: Supermenü
- Öffnet und spiegelt das originale deutsche **Omarchy `Super+Space` Menü** direkt auf dem Handy.
- Beim Öffnen des Reiters oder beim Navigieren in Untermenüs springt das echte Menü auf dem Surface live mit.
- Über das Suchfeld oben lässt sich das gesamte Menü filtern; **Bild** zeigt bei Bedarf einen Live-Screenshot des Surface-Bildschirms (Antippen aktualisiert das Bild); **Super+␣** schaltet das Menü am Surface direkt um.

### Reiter 3: Pad (Touchpad & Tastatur)
- **Pad: AN / AUS:** Sperrt das Touchpad bei Bedarf sofort und löst alle gedrückten Tasten/Mausknöpfe.
- **2x / 4x / 6x:** Regelt die Mausgeschwindigkeit.
- **Touchpad-Fläche:** Wischen bewegt die Maus (ohne Nachlaufen), Tippen sendet einen Linksklick.
- **Maustasten & Scroll:** Links, Doppelklick (**2x**), Rechts sowie Hoch-/Runter-Scrollen (**▲ / ▼**).
- **Text-/Prompt-Eingabe:** Text eingeben und mit **Tippen** nur eintippen oder mit **↵** (oder Tastatur-Enter) direkt eintippen und absenden – ideal für KI-Assistenten und Chatfenster auf dem Surface.
- **Sondertasten:** Esc, Tab, Super, Backspace, Enter, Pfeiltasten sowie `Ctrl+C` und `Ctrl+V`.

### Reiter 4: Game (Gaming-Controller)
- Oben **Pad: AN / AUS**, Ziel-Empfindlichkeit (**2x / 4x / 6x**) und **Esc**.
- Großes **Aim / Look Pad** zum Zielen und Umschauen (Tippen = Linksklick/Feuer).
- Unten links **WASD** mit Halte-Funktion (Finger gedrückt halten = laufen) samt **Q**, **E**, **SPRINT (Shift)** und **DUCKEN (Ctrl)**.
- Unten rechts **FEUER** (Linke Maustaste halten), **ZIELEN** (Rechte Maustaste halten), **SPRUNG (Space)**, **R**, **F** und **STOP** (lässt sofort alle Tasten los).

### Reiter 5: Files (SFTP-Dateibrowser)
- Zeigt oben den aktuellen Speicherverbrauch des Surface als Balken.
- **↑** geht einen Ordner nach oben, **Home** springt ins Benutzerverzeichnis, **USB** springt direkt zu eingehängten USB-Laufwerken (`/run/media`).
- Ein Tipp auf einen Ordner öffnet ihn; ein Tipp auf eine Datei lädt sie aufs Handy herunter; **Senden ↑** öffnet die Handy-Dateiauswahl und lädt die gewählte Datei in den aktuellen Surface-Ordner hoch.

### Reiter 6: Term
- Öffnet direkt eine vollwertige SSH-Konsole auf dem aktuell eingestellten Surface.

---

## 3. Bedienung direkt auf dem Surface Pro 4

### Omarchy Bar-Tray-Icon
- In der oberen Omarchy-Leiste befindet sich das **Surface Touch** Tray-Symbol.
- Ein Tipp darauf blendet das Desktop-Widget ein oder aus.

### Surface Desktop-Widget
- Schwebt frei unter Hyprland und lässt sich an den Ecken/Rändern frei skalieren oder über die Größenknöpfe kompakter stellen.
- Enthält oben die Bereiche für **Steuerung** (Touch-Profile, CPU-Kühlung, Akku, Fixes) und **Menü & Apps**.
- Unten sitzen große, fingerfreundliche **SUPER** und **SUPER+SPACE** Tasten, um das Omarchy-Menü ohne Tastatur per Touch zu bedienen.

---

## 4. Kurze Hilfe bei typischen Situationen

- **Surface wird warm oder Lüfter dreht hoch:** Im Tab *Status* unter *Prozessor* auf **Kühl (Turbo aus)** tippen oder **Auto-Kühl** + **Auto-Gov** aktivieren.
- **Bluetooth-Ton stottert beim Surfen:** Unter *Verbindungen* auf **BT-Audio Anti-Stottern** tippen (läuft ohne Passwort, vergrößert Puffer und verbindet Bluetooth automatisch neu).
- **Touch reagiert nach Standby nicht:** Im Tab *Status* auf **iptsd Neustart** tippen; für dauerhafte Abhilfe einmal **Marvell & Wake-Fix** installieren.
- **Kein WLAN unterwegs:** Handy per USB-Kabel ans Surface anschließen, USB-Tethering am Handy einschalten und im Tab *Status* ganz unten auf **USB-Tethering** tippen.
- **Surface reagiert gar nicht mehr (eingefroren):** Power-Taste am Surface ca. 10 Sekunden gedrückt halten, bis es komplett ausschaltet, kurz warten und neu einschalten.
