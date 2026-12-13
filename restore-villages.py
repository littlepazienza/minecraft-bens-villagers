#!/usr/bin/env python3
"""Deferred recovery for the 2026-12-13 stale-GC incident.

Waits until no javaw.exe (Minecraft) process exists, then rewrites
worldmap_names.properties to the canonical village set:
  - torta ville  0688ce6d... @ 487.925/610.45   (record GC-deleted at load)
  - Village 3    57a7c94e... @ 573.0/599.0      (record GC-deleted at load)
  - Village 1    b1669737... @ 658.6/639.2      (record GC-deleted at load)
Removed:
  - Savanna Village 94b681f9... (phantom persisted during load drift)
  - any c9e45cda... remnants
Kept verbatim: int-keyed torta ville entries, all regions, villagers.
Backup written first: worldmap_names.properties.bak-20261213-restore
Idempotent; safe to re-run. Log: restore-villages.log next to this script.
"""
import os, re, shutil, subprocess, time

PROPS = r"C:\Users\adminstrators1\AppData\Roaming\.minecraft\worldmap_names.properties"
LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "restore-villages.log")
TORTA = "0688ce6d-4203-413b-a596-adfed36484a4"
V3 = "57a7c94e-1b24-40ae-8af4-083d1975ea56"
V1 = "b1669737-c71d-4333-9d8d-750dd1f510f7"
PHANTOMS = ("94b681f9-f5e6-470f-aa25-69c822578ec7",
            "c9e45cda-255c-4c46-89dd-86243fb4f6ab")

def log(msg):
    line = f"{time.strftime('%H:%M:%S')} {msg}"
    print(line, flush=True)
    with open(LOG, "a", encoding="utf-8") as f:
        f.write(line + "\n")

def minecraft_running():
    out = subprocess.run(["tasklist", "/FI", "IMAGENAME eq javaw.exe", "/NH"],
                         capture_output=True, text=True).stdout
    return "javaw.exe" in out.lower()

def main():
    log("restore watcher started; waiting for Minecraft (javaw.exe) to exit...")
    while minecraft_running():
        time.sleep(10)
    time.sleep(3)
    if minecraft_running():
        return main()
    if not os.path.isfile(PROPS):
        log(f"props file missing: {PROPS} — nothing to do")
        return
    bak = PROPS + ".bak-20261213-restore"
    shutil.copy2(PROPS, bak)
    log(f"backup written: {bak}")

    with open(PROPS, encoding="utf-8") as f:
        lines = [ln.rstrip("\n") for ln in f]

    # Drop phantom Savanna records.
    lines = [ln for ln in lines
             if not any(ln.startswith(f"village.{p}.") for p in PHANTOMS)]

    def set_kv(key, value):
        nonlocal lines
        prefix = key + "="
        lines = [ln for ln in lines if not ln.startswith(prefix)]
        lines.append(key + "=" + value)

    # Canonical villages (centers from pre-incident recomputed values).
    for uuid, name, cx, cz in [
        (TORTA, "torta ville", "487.925", "610.45"),
        (V3, "Village 3", "573.0", "599.0"),
        (V1, "Village 1", "658.6", "639.2"),
    ]:
        set_kv(f"village.{uuid}.name", name)
        set_kv(f"village.{uuid}.cx", cx)
        set_kv(f"village.{uuid}.cz", cz)

    # Stable order: header, int names, village records (sorted), villagers, regions.
    header = [ln for ln in lines if ln.startswith("#")]
    ints = sorted([ln for ln in lines if re.match(r"village\.\d+=", ln)])
    vills = sorted([ln for ln in lines if re.match(r"village\.[0-9a-f-]+\.", ln)])
    rest = [ln for ln in lines if ln not in header and ln not in ints and ln not in vills]
    ordered = header + ints + vills + rest

    with open(PROPS, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(ordered) + "\n")
    log("restore done: torta ville/Village 3/Village 1 records reinstated; "
        "phantom Savanna records removed; regions + int renames untouched")

if __name__ == "__main__":
    main()
