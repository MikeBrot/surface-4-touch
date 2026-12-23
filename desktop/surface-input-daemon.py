#!/usr/bin/env python3
"""
Local-only (127.0.0.1:8798) virtual mouse (uinput) + keyboard (wtype) daemon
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

# Linux input / uinput constants
EV_SYN = 0x00
EV_KEY = 0x01
EV_REL = 0x02
SYN_REPORT = 0
REL_X = 0x00
REL_Y = 0x01
REL_WHEEL = 0x08
BTN_LEFT = 0x110
BTN_RIGHT = 0x111
BTN_MIDDLE = 0x112
BUS_USB = 0x03

UI_SET_EVBIT = 0x40045564
UI_SET_KEYBIT = 0x40045565
UI_SET_RELBIT = 0x40045566
UI_DEV_SETUP = 0x405C5503
UI_DEV_CREATE = 0x5501
UI_DEV_DESTROY = 0x5502


class VirtualMouse:
    def __init__(self):
        self.fd = os.open("/dev/uinput", os.O_WRONLY | os.O_NONBLOCK)
        for ev in (EV_SYN, EV_KEY, EV_REL):
            fcntl.ioctl(self.fd, UI_SET_EVBIT, ev)
        for btn in (BTN_LEFT, BTN_RIGHT, BTN_MIDDLE):
            fcntl.ioctl(self.fd, UI_SET_KEYBIT, btn)
        for rel in (REL_X, REL_Y, REL_WHEEL):
            fcntl.ioctl(self.fd, UI_SET_RELBIT, rel)
        # struct uinput_setup { struct input_id id (4*H); char name[80]; __u32 ff_effects_max; }
        setup = struct.pack("HHHH80sI", BUS_USB, 0x1234, 0x5678, 1, b"Surface Phone Trackpad", 0)
        fcntl.ioctl(self.fd, UI_DEV_SETUP, setup)
        fcntl.ioctl(self.fd, UI_DEV_CREATE)
        time.sleep(0.1)

    def _emit(self, ev_type, code, value):
        # 64-bit struct input_event: llHHi (timeval sec, usec, type, code, value)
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

    def click(self, button="left"):
        if button == "double":
            self.click("left")
            time.sleep(0.06)
            self.click("left")
            return
        code = {"left": BTN_LEFT, "right": BTN_RIGHT, "middle": BTN_MIDDLE}.get(button, BTN_LEFT)
        self._emit(EV_KEY, code, 1)
        self._sync()
        time.sleep(0.025)
        self._emit(EV_KEY, code, 0)
        self._sync()


MOUSE = VirtualMouse()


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
                MOUSE.move(data.get("dx", 0), data.get("dy", 0))
            elif self.path == "/click":
                MOUSE.click(data.get("button", "left"))
            elif self.path == "/scroll":
                MOUSE.scroll(data.get("dy", 0))
            elif self.path == "/type":
                send_text(str(data.get("text", "")))
            elif self.path == "/key":
                send_key(str(data.get("key", "Return")))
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
