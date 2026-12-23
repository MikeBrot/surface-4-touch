#!/usr/bin/env python3
"""Find Surface Pro 4 in local Wi-Fi network (checks saved IP first, then parallel /24 scan on port 8799)."""
import concurrent.futures
import ipaddress
import json
import re
import subprocess
import sys
import urllib.request

preferred = sys.argv[1].strip() if len(sys.argv) > 1 else ""

def probe_surface(ip, port=8799, timeout=0.45):
    try:
        url = f"http://{ip}:{port}/status"
        with urllib.request.urlopen(url, timeout=timeout) as r:
            if 200 <= r.status < 300:
                data = json.loads(r.read().decode("utf-8", errors="ignore"))
                if isinstance(data, dict) and data.get("online") is True:
                    return ip
    except Exception:
        pass
    return None

def get_wifi_cidrs():
    out = subprocess.run(["ip", "-4", "-o", "addr", "show"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout
    cidrs = []
    for line in out.splitlines():
        parts = line.split()
        if len(parts) < 4:
            continue
        iface = parts[1]
        cidr = parts[3]
        if any(iface.startswith(p) for p in ("wlan", "wlp", "wifi", "swlan")):
            cidrs.append((iface, cidr))
    # Fallback: any RFC1918 non-USB, non-loopback interface
    if not cidrs:
        for line in out.splitlines():
            parts = line.split()
            if len(parts) < 4:
                continue
            iface, cidr = parts[1], parts[3]
            if iface == "lo" or any(iface.startswith(p) for p in ("rndis", "usb", "ncm", "rmnet", "ccmni", "tun")):
                continue
            ip_str = cidr.split("/")[0]
            try:
                if ipaddress.ip_address(ip_str).is_private:
                    cidrs.append((iface, cidr))
            except Exception:
                pass
    return cidrs

def main():
    # 1. Fast check saved IP
    if preferred and re.match(r"^\d+\.\d+\.\d+\.\d+$", preferred) and preferred != "127.0.0.1":
        if probe_surface(preferred, timeout=0.9):
            print(preferred)
            sys.exit(0)

    cidrs = get_wifi_cidrs()
    if not cidrs:
        print("NO_WIFI")
        sys.exit(1)

    # 2. Check ARP/neighbor table first for speed
    seen = set()
    neighbors = []
    for iface, _ in cidrs:
        out = subprocess.run(["ip", "-4", "neigh", "show", "dev", iface], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout
        for line in out.splitlines():
            ip = line.split()[0]
            if re.match(r"^\d+\.\d+\.\d+\.\d+$", ip) and ip not in seen:
                seen.add(ip)
                neighbors.append(ip)
    if neighbors:
        with concurrent.futures.ThreadPoolExecutor(max_workers=24) as ex:
            for res in ex.map(probe_surface, neighbors):
                if res:
                    print(res)
                    sys.exit(0)

    # 3. Full parallel /24 scan
    for _, cidr in cidrs:
        try:
            net = ipaddress.ip_interface(cidr).network
            my_ip = cidr.split("/")[0]
            if net.num_addresses > 512:
                # Scan /24 around our own IP
                net = ipaddress.ip_network(f"{my_ip}/24", strict=False)
            hosts = [str(h) for h in net.hosts() if str(h) != my_ip and str(h) not in seen]
            with concurrent.futures.ThreadPoolExecutor(max_workers=64) as ex:
                for res in ex.map(probe_surface, hosts):
                    if res:
                        print(res)
                        sys.exit(0)
        except Exception:
            pass

    print("NOT_FOUND")
    sys.exit(1)

if __name__ == "__main__":
    main()
