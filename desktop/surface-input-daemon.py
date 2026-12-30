#!/usr/bin/env python3
"""
Local-only (127.0.0.1:8798) virtual mouse + gaming keyboard (uinput) + text (wtype) daemon
for Surface Pro 4 Omarchy Linux, controlled securely over SSH from the phone.
"""
import fcntl
import http.server
import json
import os
import struct
import subprocess
import time

PORT = 8798

EV_SYN = 0x00
EV_KEY = 0x01
EV_REL = 0x02
EV_ABS = 0x03
SYN_REPORT = 0
REL_X = 0x00
REL_Y = 0x01
REL_WHEEL = 0x08
ABS_X = 0x00
ABS_Y = 0x01
ABS_RX = 0x03
ABS_RY = 0x04
BTN_LEFT = 0x110
BTN_RIGHT = 0x111
BTN_MIDDLE = 0x112
BTN_SOUTH = 0x130
BTN_EAST = 0x131
BTN_C = 0x132
BTN_Z = 0x135
BTN_THUMBL = 0x13D
BUS_USB = 0x03

UI_SET_EVBIT = 0x40045564
UI_SET_KEYBIT = 0x40045565
UI_SET_RELBIT = 0x40045566
UI_SET_ABSBIT = 0x40045567
UI_DEV_SETUP = 0x405C5503
UI_ABS_SETUP = 0x401C5504
UI_DEV_CREATE = 0x5501

GAME_KEYS = {
    "esc": 1, "1": 2, "2": 3, "3": 4, "4": 5,
    "tab": 15, "q": 16, "w": 17, "e": 18, "r": 19,
    "enter": 28, "ctrl": 29, "a": 30, "s": 31, "d": 32, "f": 33, "g": 34,
    "shift": 42, "z": 44, "x": 45, "c": 46, "space": 57,
    "up": 103, "left": 105, "right": 106, "down": 108,
}


class VirtualInput:
    def __init__(self):
        self.fd = os.open("/dev/uinput", os.O_WRONLY | os.O_NONBLOCK)
        for ev in (EV_SYN, EV_KEY, EV_REL):
            fcntl.ioctl(self.fd, UI_SET_EVBIT, ev)
        for btn in (BTN_LEFT, BTN_RIGHT, BTN_MIDDLE):
            fcntl.ioctl(self.fd, UI_SET_KEYBIT, btn)
        for code in GAME_KEYS.values():
            fcntl.ioctl(self.fd, UI_SET_KEYBIT, code)
        for rel in (REL_X, REL_Y, REL_WHEEL):
            fcntl.ioctl(self.fd, UI_SET_RELBIT, rel)
        setup = struct.pack("HHHH80sI", BUS_USB, 0x1234, 0x5679, 1, b"Surface Phone Gaming Pad", 0)
        fcntl.ioctl(self.fd, UI_DEV_SETUP, setup)
        fcntl.ioctl(self.fd, UI_DEV_CREATE)
        time.sleep(0.1)

    def _emit(self, ev_type, code, value):
        ev = struct.pack("llHHi", 0, 0, ev_type, code, int(value))
        os.write(self.fd, ev)

    def _sync(self):
        self._emit(EV_SYN, SYN_REPORT, 0)

    def move(self, dx, dy):
        if dx:
            self._emit(EV_REL, REL_X, int(dx))
        if dy:
            self._emit(EV_REL, REL_Y, int(dy))
        self._sync()

    def scroll(self, dy):
        if dy:
            self._emit(EV_REL, REL_WHEEL, int(dy))
            self._sync()

    def btn_state(self, button, down):
        code = {"left": BTN_LEFT, "right": BTN_RIGHT, "middle": BTN_MIDDLE}.get(button, BTN_LEFT)
        self._emit(EV_KEY, code, 1 if down else 0)
        self._sync()

    def click(self, button="left"):
        if button == "double":
            self.click("left")
            time.sleep(0.06)
            self.click("left")
            return
        self.btn_state(button, True)
        time.sleep(0.025)
        self.btn_state(button, False)

    def key_state(self, key_name, down):
        code = GAME_KEYS.get(key_name.lower())
        if code is not None:
            self._emit(EV_KEY, code, 1 if down else 0)
            self._sync()

    def key_tap(self, key_name):
        code = GAME_KEYS.get(key_name.lower())
        if code is not None:
            self._emit(EV_KEY, code, 1)
            self._sync()
            time.sleep(0.03)
            self._emit(EV_KEY, code, 0)
            self._sync()

    def release_all(self):
        for btn in (BTN_LEFT, BTN_RIGHT, BTN_MIDDLE):
            self._emit(EV_KEY, btn, 0)
        for code in GAME_KEYS.values():
            self._emit(EV_KEY, code, 0)
        self._sync()


VDEV = VirtualInput()


class VirtualNunchuk:
    def __init__(self):
        self.fd = os.open("/dev/uinput", os.O_WRONLY | os.O_NONBLOCK)
        for ev in (EV_SYN, EV_KEY, EV_ABS):
            fcntl.ioctl(self.fd, UI_SET_EVBIT, ev)
        for btn in (BTN_SOUTH, BTN_EAST, BTN_C, BTN_Z, BTN_THUMBL):
            fcntl.ioctl(self.fd, UI_SET_KEYBIT, btn)
        for axis in (ABS_X, ABS_Y, ABS_RX, ABS_RY):
            fcntl.ioctl(self.fd, UI_SET_ABSBIT, axis)
            # struct uinput_abs_setup { __u16 code; struct input_absinfo { s32 value, min, max, fuzz, flat, res } }
            abs_setup = struct.pack("H2xiiiiii", axis, 0, -32767, 32767, 16, 128, 0)
            fcntl.ioctl(self.fd, UI_ABS_SETUP, abs_setup)
        setup = struct.pack("HHHH80sI", BUS_USB, 0x1234, 0x567A, 1, b"Surface Phone Nunchuk", 0)
        fcntl.ioctl(self.fd, UI_DEV_SETUP, setup)
        fcntl.ioctl(self.fd, UI_DEV_CREATE)
        time.sleep(0.05)

    def _emit(self, ev_type, code, value):
        ev = struct.pack("llHHi", 0, 0, ev_type, code, int(value))
        os.write(self.fd, ev)

    def _sync(self):
        self._emit(EV_SYN, SYN_REPORT, 0)

    def _clamp(self, v):
        iv = int(round(float(v) * 32767.0))
        return max(-32767, min(32767, iv))

    def update(self, data):
        changed = False
        if "sx" in data:
            self._emit(EV_ABS, ABS_X, self._clamp(data["sx"]))
            changed = True
        if "sy" in data:
            self._emit(EV_ABS, ABS_Y, self._clamp(data["sy"]))
            changed = True
        if "tx" in data:
            self._emit(EV_ABS, ABS_RX, self._clamp(data["tx"]))
            changed = True
        if "ty" in data:
            self._emit(EV_ABS, ABS_RY, self._clamp(data["ty"]))
            changed = True
        if "c" in data and data["c"] is not None:
            v = 1 if data["c"] else 0
            self._emit(EV_KEY, BTN_C, v)
            self._emit(EV_KEY, BTN_SOUTH, v)
            changed = True
        if "z" in data and data["z"] is not None:
            v = 1 if data["z"] else 0
            self._emit(EV_KEY, BTN_Z, v)
            self._emit(EV_KEY, BTN_EAST, v)
            changed = True
        if changed:
            self._sync()
        if data.get("shake"):
            self._emit(EV_KEY, BTN_THUMBL, 1)
            self._sync()
            time.sleep(0.06)
            self._emit(EV_KEY, BTN_THUMBL, 0)
            self._sync()

    def release_all(self):
        for axis in (ABS_X, ABS_Y, ABS_RX, ABS_RY):
            self._emit(EV_ABS, axis, 0)
        for btn in (BTN_SOUTH, BTN_EAST, BTN_C, BTN_Z, BTN_THUMBL):
            self._emit(EV_KEY, btn, 0)
        self._sync()


try:
    NUNCHUK = VirtualNunchuk()
except Exception:
    NUNCHUK = None


def wayland_env():
    env = os.environ.copy()
    uid = os.getuid()
    rdir = f"/run/user/{uid}"
    env["XDG_RUNTIME_DIR"] = rdir
    if "WAYLAND_DISPLAY" not in env:
        for name in ("wayland-1", "wayland-0"):
            if os.path.exists(os.path.join(rdir, name)):
                env["WAYLAND_DISPLAY"] = name
                break
    return env


def send_text(text):
    if not text:
        return
    subprocess.run(["wtype", "--", text], env=wayland_env(), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=4)


def send_key(key):
    env = wayland_env()
    if key.startswith("ctrl+"):
        k = key.split("+", 1)[1]
        cmd = ["wtype", "-M", "ctrl", "-k", k, "-m", "ctrl"]
    elif key.startswith("alt+"):
        k = key.split("+", 1)[1]
        cmd = ["wtype", "-M", "alt", "-k", k, "-m", "alt"]
    elif key == "super":
        cmd = ["wtype", "-k", "Super_L"]
    else:
        cmd = ["wtype", "-k", key]
    subprocess.run(cmd, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=4)


class Handler(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0") or 0)
        raw = self.rfile.read(n) if n > 0 else b"{}"
        try:
            data = json.loads(raw.decode("utf-8"))
        except Exception:
            data = {}
        try:
            if self.path == "/move":
                VDEV.move(data.get("dx", 0), data.get("dy", 0))
            elif self.path == "/click":
                VDEV.click(data.get("button", "left"))
            elif self.path == "/btn":
                VDEV.btn_state(data.get("button", "left"), bool(data.get("down", False)))
            elif self.path == "/scroll":
                VDEV.scroll(data.get("dy", 0))
            elif self.path == "/type":
                send_text(str(data.get("text", "")))
            elif self.path == "/key":
                send_key(str(data.get("key", "Return")))
            elif self.path == "/gkey":
                if data.get("tap"):
                    VDEV.key_tap(str(data.get("key", "space")))
                else:
                    VDEV.key_state(str(data.get("key", "w")), bool(data.get("down", False)))
            elif self.path == "/nunchuk":
                if NUNCHUK is not None:
                    NUNCHUK.update(data)
            elif self.path == "/release_all":
                VDEV.release_all()
                if NUNCHUK is not None:
                    NUNCHUK.release_all()
            body = b'{"ok":true}'
            self.send_response(200)
        except Exception as e:
            body = json.dumps({"ok": False, "error": str(e)}).encode("utf-8")
            self.send_response(500)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/health":
            body = b'{"ok":true}'
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404)
            self.end_headers()

    def log_message(self, format, *args):
        return


if __name__ == "__main__":
    server = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.serve_forever()
