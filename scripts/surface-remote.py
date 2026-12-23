#!/usr/bin/env python3
"""Fast SSH-multiplexed remote mouse, keyboard & gaming pad sender."""
import json
import subprocess
import sys

if len(sys.argv) < 4:
    sys.exit(1)

user = sys.argv[1]
host = sys.argv[2]
action = sys.argv[3]
args = sys.argv[4:]

try:
    with open("/tmp/surface-target", "w") as f:
        f.write(f"{user}@{host}\n")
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
ctl = f"/tmp/surface-ctl-{user}@{host}"
ssh_cmd = [
    "ssh",
    "-i", "/root/.ssh/surface_ed25519",
    "-o", "BatchMode=yes",
    "-o", "StrictHostKeyChecking=accept-new",
    "-o", "ConnectTimeout=3",
    "-o", "ControlMaster=auto",
    "-o", f"ControlPath={ctl}",
    "-o", "ControlPersist=300",
    f"{user}@{host}",
    f"curl -sf -m 2 -X POST -H 'Content-Type: application/json' --data-binary @- http://127.0.0.1:8798{path}",
]
p = subprocess.run(ssh_cmd, input=body, text=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=5)
if p.returncode != 0:
    sys.exit(1)
