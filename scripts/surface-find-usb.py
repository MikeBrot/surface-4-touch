#!/usr/bin/env python3
"""Detect Surface Pro 4 IP over Android USB Tethering (rndis/usb/ncm)."""
import concurrent.futures
import ipaddress
import re
import socket
import subprocess
import sys

def get_usb_ifaces():
    out = subprocess.run(["ip", "-4", "-o", "addr", "show"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout
    found = []
    for line in out.splitlines():
        parts = line.split()
        if len(parts) < 4:
            continue
        iface = parts[1]
        cidr = parts[3]
        if any(iface.startswith(p) for p in ("rndis", "usb", "ncm", "eth")):
            found.append((iface, cidr))
    return found

def probe(ip, port=8799):
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(0.35)
    try:
        if s.connect_ex((ip, port)) == 0:
            return ip
    except Exception:
        pass
    finally:
        s.close()
    return None

def main():
    ifaces = get_usb_ifaces()
    if not ifaces:
        print("NO_USB_TETHER")
        sys.exit(1)

    # 1. Check neighbor table first
    for iface, cidr in ifaces:
        out = subprocess.run(["ip", "-4", "neigh", "show", "dev", iface], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout
        for line in out.splitlines():
            ip = line.split()[0]
            if re.match(r"^\d+\.\d+\.\d+\.\d+$", ip):
                if probe(ip, 8799) or probe(ip, 22):
                    print(ip)
                    sys.exit(0)

    # 2. Fast parallel scan of the /24 USB tethering subnet for port 8799
    for iface, cidr in ifaces:
        try:
            net = ipaddress.ip_interface(cidr).network
            my_ip = cidr.split("/")[0]
            if net.num_addresses > 512:
                continue
            hosts = [str(h) for h in net.hosts() if str(h) != my_ip]
            with concurrent.futures.ThreadPoolExecutor(max_workers=48) as ex:
                for res in ex.map(probe, hosts):
                    if res:
                        print(res)
                        sys.exit(0)
        except Exception:
            pass

    print("NOT_FOUND")
    sys.exit(1)

if __name__ == "__main__":
    main()
