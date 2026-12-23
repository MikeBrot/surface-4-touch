#!/usr/bin/env python3
"""
Reads the real Omarchy Super+Space menu (omarchy-menu.jsonc + German i18n)
from the Surface Pro 4 over multiplexed SSH, and runs any menu action on it.
Usage:
  surface-omarchy-menu list <user> <host> [parent_id] [query]
  surface-omarchy-menu run  <user> <host> <action_cmd>
"""
import json
import shlex
import subprocess
import sys

mode = sys.argv[1] if len(sys.argv) > 1 else "list"
user = sys.argv[2] if len(sys.argv) > 2 else "oparchy"
host = sys.argv[3] if len(sys.argv) > 3 else "192.168.178.99"

ssh_port = "2222" if host == "127.0.0.1" else "22"
ctl = f"/tmp/surface-ctl-{user}@{host}-{ssh_port}"
ssh_base = [
    "ssh", "-p", ssh_port, "-i", "/root/.ssh/surface_ed25519",
    "-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=accept-new",
    "-o", "ConnectTimeout=3", "-o", "ControlMaster=auto",
    "-o", f"ControlPath={ctl}", "-o", "ControlPersist=300",
    f"{user}@{host}",
]

if mode == "run":
    act = sys.argv[4] if len(sys.argv) > 4 else ""
    if not act:
        sys.exit(0)
    remote_cmd = (
        'export XDG_RUNTIME_DIR=/run/user/$(id -u); '
        'export WAYLAND_DISPLAY=wayland-1; '
        'export DISPLAY=:0; '
        'export HYPRLAND_INSTANCE_SIGNATURE=$(ls /run/user/$(id -u)/hypr/ 2>/dev/null | head -n1); '
        'export OMARCHY_PATH="$HOME/omarchy"; '
        'export PATH="$OMARCHY_PATH/bin:$HOME/.local/bin:$PATH"; '
        f'setsid nohup bash -lc {shlex.quote(act)} >/dev/null 2>&1 </dev/null &'
    )
    subprocess.run(ssh_base + [remote_cmd], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5)
    print("OK")
    sys.exit(0)

parent_id = sys.argv[4] if len(sys.argv) > 4 and sys.argv[4] else "root"
query = sys.argv[5] if len(sys.argv) > 5 else ""

remote_py = """
import json, os, re, sys

parent = sys.argv[1] or "root"
query = (sys.argv[2] if len(sys.argv) > 2 else "").strip().lower()

def load_jsonc(path):
    if not os.path.exists(path):
        return {}
    raw = open(path, encoding="utf-8", errors="ignore").read()
    # Strip // comments outside strings line by line
    lines = []
    for line in raw.splitlines():
        s = line.lstrip()
        if s.startswith("//"):
            continue
        lines.append(line)
    txt = "\\n".join(lines)
    txt = re.sub(r",(\\s*[}\\]])", r"\\1", txt)
    try:
        d = json.loads(txt)
        return d.get("items", d) if isinstance(d, dict) else {}
    except Exception:
        return {}

base = os.path.expanduser("~/omarchy/default/omarchy/omarchy-menu.jsonc")
ext  = os.path.expanduser("~/.config/omarchy/extensions/omarchy-menu.jsonc")
i18n_path = os.path.expanduser("~/omarchy/default/i18n/de/menu.json")

merged = {}
for src in (load_jsonc(base), load_jsonc(ext)):
    for k, v in src.items():
        if isinstance(v, dict):
            cur = dict(merged.get(k, {}))
            cur.update(v)
            merged[k] = cur

i18n = {}
if os.path.exists(i18n_path):
    try:
        i18n = json.load(open(i18n_path, encoding="utf-8"))
    except Exception:
        pass

items = []
has_children = set()
for k, v in merged.items():
    p = v.get("parent")
    if p is None:
        p = k.rsplit(".", 1)[0] if "." in k else "root"
    has_children.add(p)

for k, v in merged.items():
    if k == "root":
        continue
    p = v.get("parent")
    if p is None:
        p = k.rsplit(".", 1)[0] if "." in k else "root"
    label = (i18n.get(k, {}).get("label") if isinstance(i18n.get(k), dict) else None) or v.get("label") or k
    action = v.get("action") or ""
    target = v.get("target") or ""
    is_menu = (not action) and (not target) and (k in has_children)
    if k == "apps":
        is_menu = False
    entry = {
        "id": k,
        "parent": p,
        "label": label,
        "enLabel": v.get("label") or k,
        "kind": "menu" if is_menu else ("link" if target else "action"),
        "action": action,
        "target": target,
    }
    if query:
        hay = (label + " " + entry["enLabel"] + " " + k).lower()
        if query in hay:
            items.append(entry)
    elif p == parent:
        items.append(entry)

parent_label = (i18n.get(parent, {}).get("label") if isinstance(i18n.get(parent), dict) else None) or merged.get(parent, {}).get("label") or ("Omarchy Menü" if parent == "root" else parent)
up_parent = "" if parent == "root" else (parent.rsplit(".", 1)[0] if "." in parent else "root")
print(json.dumps({"ok": True, "parent": parent, "parentLabel": parent_label, "up": up_parent, "items": items[:50]}, ensure_ascii=False))
"""

try:
    p = subprocess.run(
        ssh_base + [f"python3 - {shlex.quote(parent_id)} {shlex.quote(query)}"],
        input=remote_py, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, timeout=6
    )
    if p.returncode == 0 and p.stdout.strip():
        print(p.stdout.strip())
    else:
        print(json.dumps({"ok": False, "parent": parent_id, "parentLabel": "Omarchy Menü", "up": "", "items": []}))
except Exception:
    print(json.dumps({"ok": False, "parent": parent_id, "parentLabel": "Omarchy Menü", "up": "", "items": []}))
