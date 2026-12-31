#!/usr/bin/env python3
"""Lightweight CPU load, clock frequency, and core/thread streamer for oparchy.power."""

import glob
import json
import os
import signal
import sys
import threading

stop_event = threading.Event()


def handle_signal(_signum, _frame):
    stop_event.set()


def read_cpu_times():
    try:
        with open("/proc/stat", "r") as f:
            parts = f.readline().split()[1:]
        vals = [int(x) for x in parts[:8]]
        idle = vals[3] + (vals[4] if len(vals) > 4 else 0)
        return sum(vals), idle
    except Exception:
        return None


def read_topology():
    pairs = set()
    for p in glob.glob("/sys/devices/system/cpu/cpu[0-9]*/topology/core_id"):
        d = os.path.dirname(p)
        try:
            cid = int(open(p).read().strip())
            pid = int(open(os.path.join(d, "physical_package_id")).read().strip())
            pairs.add((pid, cid))
        except Exception:
            pass
    threads = os.cpu_count() or 0
    cores = len(pairs) if pairs else threads
    return cores, threads


def cpu_index(path):
    try:
        return int(path.split("/cpu")[2].split("/")[0])
    except Exception:
        return 0


def read_freqs_mhz():
    paths = sorted(
        glob.glob("/sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq"),
        key=cpu_index,
    )
    freqs = []
    for p in paths:
        try:
            khz = int(open(p).read().strip())
            if khz > 0:
                freqs.append(round(khz / 1000.0))
        except Exception:
            pass
    avg = round(sum(freqs) / len(freqs)) if freqs else 0
    return avg, freqs


def main():
    signal.signal(signal.SIGTERM, handle_signal)
    signal.signal(signal.SIGINT, handle_signal)

    cores, threads = read_topology()
    prev = read_cpu_times()
    wait_s = 0.25

    while not stop_event.is_set():
        stop_event.wait(wait_s)
        wait_s = 1.0
        if stop_event.is_set():
            break

        cur = read_cpu_times()
        cpu_pct = None
        if prev and cur:
            dt = cur[0] - prev[0]
            di = cur[1] - prev[1]
            if dt > 0:
                cpu_pct = round(max(0.0, min(100.0, (dt - di) * 100.0 / dt)), 1)
        prev = cur

        avg_mhz, core_freqs = read_freqs_mhz()
        payload = {
            "cpu_pct": cpu_pct,
            "cpu_freq_mhz": avg_mhz,
            "cpu_cores": cores,
            "cpu_threads": threads,
            "cpu_core_freqs_mhz": core_freqs,
        }
        try:
            sys.stdout.write(json.dumps(payload, separators=(",", ":")) + "\n")
            sys.stdout.flush()
        except BrokenPipeError:
            break


if __name__ == "__main__":
    main()
