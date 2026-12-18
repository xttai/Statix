"""Summarize Statix process samples from Measure-Statix.ps1. No external dependencies."""
import csv
import re
import statistics as stats
import sys
from pathlib import Path

def read_samples(file):
    text = Path(file).read_text(encoding="utf-8-sig")
    pid, hz = text.splitlines()[:2]
    hz = int(hz)
    samples = []
    for block in re.split(r"(?m)(?=^\d+\.\d+ \d+\.\d+$)", text)[1:]:
        lines = block.splitlines()
        if len(lines) < 12:
            continue
        user, system, threads = map(int, lines[1].split())
        t = float(lines[0].split()[0])
        def field(key):
            return int(re.search(re.escape(key) + r"\s+(\d+)", block)[1])
        ticks = user + system
        cpu = ""
        if samples:
            prev = samples[-1]
            cpu = round(100 * (ticks - prev["ticks"]) / hz / (t - prev["uptime"]), 3)
        footer = [int(line) for line in lines[2:] if line.isdigit()]
        if len(footer) < 2:
            continue
        samples.append(dict(uptime=t, ticks=ticks, threads=threads, core_percent=cpu,
                      pss_kib=field("TOTAL PSS:"), swap_pss_kib=field("TOTAL SWAP PSS:"),
                      java_kib=field("Java Heap:"), native_kib=field("Native Heap:"),
                      graphics_kib=field("Graphics:"), code_kib=field("Code:"),
                      views=field("Views:"), activities=field("Activities:"),
                      windows=footer[0], root_readers=footer[1], awake=footer[2] if len(footer)>2 else ""))
    return samples, hz

def summary(samples, hz):
    if len(samples)<2:
        raise ValueError("Need two complete samples")
    secs = samples[-1]["uptime"] - samples[0]["uptime"]
    cpu = 100 * (samples[-1]["ticks"] - samples[0]["ticks"]) / hz / secs
    print("n=%d seconds=%.1f cpu=%.3f%% of one core"%(len(samples),secs,cpu))
    for key in list(samples[0])[4:]+["threads"]:
        values = [r[key] for r in samples if r[key]!=""]
        if values:
            print(key, "first", values[0], "last", values[-1], "mean",round(stats.mean(values),1),"min",min(values),"max",max(values))

if __name__ == "__main__":
    for name in sys.argv[1:]:
        samples,hz = read_samples(name)
        print(name)
        summary(samples,hz)
        with Path(name).with_suffix(".csv").open("w",encoding="utf-8",newline="") as stream:
            out = csv.DictWriter(stream,fieldnames=list(samples[0]))
            out.writeheader()
            out.writerows(samples)
