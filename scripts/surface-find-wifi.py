#!/usr/bin/env python3
"""
Scan local Wi-Fi network for Surface Pro 4 Monitor (port 8799) AND Omarchy/Linux SSH hosts (port 22).
Usage:
  surface-find-wifi [preferred_ip]            -> prints best IP (or NO_WIFI / NOT_FOUND)
  surface-find-wifi --list [preferred_ip]     -> prints JSON {"ok":bool,"best":"...","hosts":[...]}
"""
import concurrent.futures
import ipaddress
import json
import re
import socket
import subprocess
import sys
import urllib.request

list_mode = False
args = sys.argv[1:]
if args and args[0] == "--list":
    list_mode = True
    args = args[1:]
preferred = args[0].strip() if args else ""

def probe_monitor(ip, port=8799, timeout=0.45):
    try:
        url = f"http://{ip}:{port}/status"
        with urllib.request.urlopen(url, timeout=timeout) as r:
            if 200 <= r.status < 300:
                data = json.loads(r.read().decode("utf-8", errors="ignore"))
                if isinstance(data, dict) and data.get("online") is True:
                    hn = str(data.get("hostname") or ip)
                    return {"ip": ip, "name": hn, "kind": "surface"}
    except Exception:
        pass
    return None

def probe_ssh(ip, port=22, timeout=0.40):
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(timeout)
    try:
        if s.connect_ex((ip, port)) != 0:
            return None
        banner = ""
        try:
            banner = s.recv(128).decode("utf-8", errors="ignore").strip()
        except Exception:
            pass
        if not banner.startswith("SSH-"):
            return None
        hn = ""
        try:
            hn = socket.gethostbyaddr(ip)[0]
        except Exception:
            pass
        label = hn if hn else ip
        low = (label + " " + banner).lower()
        is_oma = any(k in low for k in ("omarchy", "surface", "arch"))
        return {
            "ip": ip,
            "name": label,
            "kind": "omarchy" if is_oma else "ssh",
            "banner": banner[:40],
        }
    except Exception:
        return None
    finally:
        s.close()

def probe_host(ip):
    m = probe_monitor(ip)
    if m:
        return m
    return probe_ssh(ip)

def get_wifi_cidrs():
    out = subprocess.run(["ip", "-4", "-o", "addr", "show"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout
    cidrs = []
    for line in out.splitlines():
        parts = line.split()
        if len(parts) < 4:
            continue
        iface, cidr = parts[1], parts[3]
        if any(iface.startswith(p) for p in ("wlan", "wlp", "wifi", "swlan")):
            cidrs.append((iface, cidr))
    if not cidrs:
        for line in out.splitlines():
            parts = line.split()
            if len(parts) < 4:
                continue
            iface, cidr = parts[1], parts[3]
            if iface == "lo" or any(iface.startswith(p) for p in ("rndis", "usb", "ncm", "rmnet", "ccmni", "tun")):
                continue
            try:
                if ipaddress.ip_address(cidr.split("/")[0]).is_private:
                    cidrs.append((iface, cidr))
            except Exception:
                pass
    return cidrs

def rank(entry):
    k = entry.get("kind", "")
    if k == "surface":
        return 0
    if k == "omarchy":
        return 1
    return 2

def main():
    cidrs = get_wifi_cidrs()
    if not cidrs:
        if list_mode:
            print(json.dumps({"ok": False, "error": "NO_WIFI", "best": "", "hosts": []}))
        else:
            print("NO_WIFI")
        sys.exit(1)

    targets = []
    seen = set()
    if preferred and re.match(r"^\d+\.\d+\.\d+\.\d+$", preferred) and preferred != "127.0.0.1":
        targets.append(preferred)
        seen.add(preferred)

    for _, cidr in cidrs:
        try:
            my_ip = cidr.split("/")[0]
            seen.add(my_ip)
            net = ipaddress.ip_interface(cidr).network
            if net.num_addresses > 512:
                net = ipaddress.ip_network(f"{my_ip}/24", strict=False)
            for h in net.hosts():
                hs = str(h)
                if hs not in seen:
                    seen.add(hs)
                    targets.append(hs)
        except Exception:
            pass

    found = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=64) as ex:
        for res in ex.map(probe_host, targets):
            if res:
                found.append(res)

    found.sort(key=lambda e: (rank(e), e["ip"] != preferred, e["ip"]))
    best = found[0]["ip"] if found else ""
    payload = {"ok": bool(found), "best": best, "hosts": found[:12]}
    try:
        with open("/tmp/surface-wifi-hosts.json", "w", encoding="utf-8") as wf:
            json.dump(payload, wf, ensure_ascii=False)
    except Exception:
        pass

    if list_mode:
        print(json.dumps(payload, ensure_ascii=False))
        sys.exit(0)

    if best:
        print(best)
        sys.exit(0)
    print("NOT_FOUND")
    sys.exit(1)

if __name__ == "__main__":
    main()
