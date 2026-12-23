#!/usr/bin/env python3
"""Fast SSH-multiplexed remote mouse, keyboard & gaming pad sender with anti-backlog lock."""
import fcntl
import json
import os
import subprocess
import sys

if len(sys.argv) < 4:
    sys.exit(1)

user = sys.argv[1]
host = sys.argv[2]
action = sys.argv[3]
args = sys.argv[4:]

if action == "move" and os.path.exists("/tmp/surface-pad-off"):
    sys.exit(0)

try:
    with open("/tmp/surface-target", "w") as f:
        f.write(f"{user}@{host}\n")
except Exception:
    pass

# Drop overlapping move events immediately so dragging never queues up a backlog!
lock_fd = None
if action == "move":
    try:
        lock_fd = open("/tmp/surface-move.lock", "w")
        fcntl.flock(lock_fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        sys.exit(0)
    except Exception:
        pass

if action == "move" and len(args) >= 2:
    path = "/move"
    payload = {"dx": int(float(args[0])), "dy": int(float(args[1]))}
elif action == "click":
    path = "/click"
    payload = {"button": args[0] if args else "left"}
elif action == "btndown":
    path = "/btn"
    payload = {"button": args[0] if args else "left", "down": True}
elif action == "btnup":
    path = "/btn"
    payload = {"button": args[0] if args else "left", "down": False}
elif action == "scroll" and len(args) >= 1:
    path = "/scroll"
    payload = {"dy": int(float(args[0]))}
elif action == "type" and len(args) >= 1:
    path = "/type"
    payload = {"text": " ".join(args)}
elif action == "key" and len(args) >= 1:
    path = "/key"
    payload = {"key": args[0]}
elif action == "gdown" and len(args) >= 1:
    path = "/gkey"
    payload = {"key": args[0], "down": True}
elif action == "gup" and len(args) >= 1:
    path = "/gkey"
    payload = {"key": args[0], "down": False}
elif action == "gtap" and len(args) >= 1:
    path = "/gkey"
    payload = {"key": args[0], "tap": True}
elif action == "release_all":
    path = "/release_all"
    payload = {}
else:
    sys.exit(1)

body = json.dumps(payload, ensure_ascii=False)
ssh_port = "2222" if host == "127.0.0.1" else "22"
ctl = f"/tmp/surface-ctl-{user}@{host}-{ssh_port}"
ssh_cmd = [
    "ssh",
    "-p", ssh_port, "-i", "/root/.ssh/surface_ed25519",
    "-o", "BatchMode=yes",
    "-o", "StrictHostKeyChecking=accept-new",
    "-o", "ConnectTimeout=2",
    "-o", "ControlMaster=auto",
    "-o", f"ControlPath={ctl}",
    "-o", "ControlPersist=300",
    f"{user}@{host}",
    f"curl -sf -m 1 -X POST -H 'Content-Type: application/json' --data-binary @- http://127.0.0.1:8798{path}",
]
try:
    subprocess.run(ssh_cmd, input=body, text=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=3)
except Exception:
    pass
finally:
    if lock_fd is not None:
        try:
            fcntl.flock(lock_fd, fcntl.LOCK_UN)
            lock_fd.close()
        except Exception:
            pass
