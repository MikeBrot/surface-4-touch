#!/usr/bin/env python3
"""List a directory + disk storage summary on the Surface Pro 4 over multiplexed SSH."""
import json
import shlex
import subprocess
import sys

user = sys.argv[1] if len(sys.argv) > 1 else "oparchy"
host = sys.argv[2] if len(sys.argv) > 2 else "192.168.178.99"
rdir = sys.argv[3] if len(sys.argv) > 3 else "/home/oparchy"

ssh_port = "2222" if host == "127.0.0.1" else "22"
ctl = f"/tmp/surface-ctl-{user}@{host}-{ssh_port}"
remote_py = """
import json, os, shutil, sys
d = os.path.abspath(os.path.expanduser(sys.argv[1]))
items = []
disk_used = 0.0
disk_total = 0.0
disk_pct = 0
media_dir = f"/run/media/{os.environ.get('USER', 'oparchy')}"
if not os.path.isdir(media_dir):
    media_dir = "/run/media"
try:
    du = shutil.disk_usage(d if os.path.exists(d) else "/")
    disk_used = round(du.used / (1024**3), 1)
    disk_total = round(du.total / (1024**3), 1)
    disk_pct = round(du.used * 100 / du.total) if du.total > 0 else 0
except Exception:
    pass
try:
    for e in sorted(os.scandir(d), key=lambda x: (not x.is_dir(), x.name.lower())):
        if e.name.startswith("."):
            continue
        try:
            st = e.stat()
            sz = st.st_size
            sstr = f"{sz/1048576:.1f} MB" if sz >= 1048576 else (f"{sz/1024:.0f} KB" if sz >= 1024 else f"{sz} B")
            items.append({"name": e.name, "path": e.path, "dir": e.is_dir(), "size": "" if e.is_dir() else sstr})
        except Exception:
            pass
    print(json.dumps({
        "ok": True, "dir": d, "parent": os.path.dirname(d),
        "diskUsed": disk_used, "diskTotal": disk_total, "diskPct": disk_pct,
        "mediaDir": media_dir, "items": items[:60]
    }))
except Exception as ex:
    print(json.dumps({
        "ok": False, "dir": d, "parent": os.path.dirname(d),
        "diskUsed": disk_used, "diskTotal": disk_total, "diskPct": disk_pct,
        "mediaDir": media_dir, "items": [], "err": str(ex)
    }))
"""

cmd = [
    "ssh", "-p", ssh_port, "-i", "/root/.ssh/surface_ed25519",
    "-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=accept-new",
    "-o", "ConnectTimeout=3", "-o", "ControlMaster=auto",
    "-o", f"ControlPath={ctl}", "-o", "ControlPersist=300",
    f"{user}@{host}", f"python3 - {shlex.quote(rdir)}",
]
try:
    p = subprocess.run(cmd, input=remote_py, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, timeout=5)
    if p.returncode == 0 and p.stdout.strip():
        print(p.stdout.strip())
    else:
        print(json.dumps({"ok": False, "dir": rdir, "parent": "/home/oparchy", "diskUsed": 0, "diskTotal": 0, "diskPct": 0, "mediaDir": "/run/media", "items": []}))
except Exception:
    print(json.dumps({"ok": False, "dir": rdir, "parent": "/home/oparchy", "diskUsed": 0, "diskTotal": 0, "diskPct": 0, "mediaDir": "/run/media", "items": []}))
