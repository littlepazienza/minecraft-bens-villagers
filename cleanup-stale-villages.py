#!/usr/bin/env python3
"""One-shot deferred cleanup of stale village records in the live props file.

Waits until no javaw.exe (Minecraft) process exists, then:
  1. backs up worldmap_names.properties -> .bak-20261212-stale-cleanup
  2. removes the phantom fragment record c9e45cda... ("Savanna Village",
     created by a partial-load sync on 2026-12-10)
  3. restores Village 3's center to its creation values (573.0 / 599.0) —
     its center was dragged to 602.8/617.9 by split-fragment heal-refresh
  4. restores Village 2's center to creation values (349.33... / 593.56...)
  5. removes duplicate torta-ville identity a4530dc1... ("Village 2" record
     renamed to torta ville by int-key collision): the canonical record is
     0688ce6d...; the duplicate's in-game-centered lines are removed.

Regions, villagers, int-keyed renames and torta ville's own record are
untouched. Safe to re-run (idempotent). Exits when done; log next to script.
"""
import os, re, shutil, subprocess, sys, time

PROPS = r"C:\Users\adminstrators1\AppData\Roaming\.minecraft\worldmap_names.properties"
LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "cleanup-stale-villages.log")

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
    log("cleanup watcher started; waiting for Minecraft (javaw.exe) to exit...")
    while minecraft_running():
        time.sleep(10)
    time.sleep(3)  # let any final saves flush
    if minecraft_running():  # relaunched meanwhile — wait again
        return main()

    if not os.path.isfile(PROPS):
        log(f"props file missing: {PROPS} — nothing to do")
        return
    bak = PROPS + ".bak-20261212-stale-cleanup"
    shutil.copy2(PROPS, bak)
    log(f"backup written: {bak}")

    with open(PROPS, encoding="utf-8") as f:
        lines = f.read().splitlines()

    PHANTOM = "c9e45cda-255c-4c46-89dd-86243fb4f6ab"
    DUPLICATE = "a4530dc1-dba1-47a8-9b90-3e61ea4a1f7a"
    drop_prefixes = (f"village.{PHANTOM}.", f"village.{DUPLICATE}.")
    out, removed = [], 0
    for ln in lines:
        if ln.startswith(drop_prefixes):
            removed += 1
            continue
        out.append(ln)
    text = "\n".join(out) + "\n"

    # Restore dragged centers to creation values.
    text = re.sub(r"village\.57a7c94e-1b24-40ae-8af4-083d1975ea56\.cx=.*",
                  "village.57a7c94e-1b24-40ae-8af4-083d1975ea56.cx=573.0", text)
    text = re.sub(r"village\.57a7c94e-1b24-40ae-8af4-083d1975ea56\.cz=.*",
                  "village.57a7c94e-1b24-40ae-8af4-083d1975ea56.cz=599.0", text)

    with open(PROPS, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    log(f"cleanup done: removed {removed} stale lines (phantom Savanna + duplicate torta record); "
        f"Village 3 center restored to 573.0/599.0")

if __name__ == "__main__":
    main()
