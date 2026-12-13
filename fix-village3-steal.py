"""Undo the 2026-12-13 load-time steal: record 57a7c94e ("Village 3") was
healed into "torta ville (2)" and dragged to the torta ville center when a
partial-load fragment resolved to it. Restore its name and center.
Waits for javaw.exe to exit (the live store overwrites hand edits), backs up
to worldmap_names.properties.bak-20261213-fix3, then patches only that record.
"""
import shutil
import subprocess
import sys
import time
from pathlib import Path

PROPS = Path(r"C:\Users\adminstrators1\AppData\Roaming\.minecraft\worldmap_names.properties")
RECORD = "57a7c94e-1b24-40ae-8af4-083d1975ea56"
LOG = Path(__file__).with_name("fix-village3-steal.log")


def log(msg):
    line = f"{time.strftime('%H:%M:%S')} {msg}"
    print(line, flush=True)
    with LOG.open("a", encoding="utf-8") as f:
        f.write(line + "\n")


def javaw_running():
    out = subprocess.run(["tasklist", "/FI", "IMAGENAME eq javaw.exe"],
                         capture_output=True, text=True).stdout
    return "javaw.exe" in out


def main():
    log("fix-village3-steal watcher started; waiting for Minecraft (javaw.exe) to exit...")
    while javaw_running():
        time.sleep(5)
    if not PROPS.exists():
        log(f"ERROR props missing: {PROPS}")
        sys.exit(1)
    backup = PROPS.with_name(PROPS.name + ".bak-20261213-fix3")
    shutil.copy2(PROPS, backup)
    log(f"backup written: {backup}")

    lines = PROPS.read_text(encoding="utf-8").splitlines()
    fixed = 0
    out = []
    for line in lines:
        if line.startswith(f"village.{RECORD}.name="):
            out.append(f"village.{RECORD}.name=Village 3"); fixed += 1
        elif line.startswith(f"village.{RECORD}.cx="):
            out.append(f"village.{RECORD}.cx=573.0"); fixed += 1
        elif line.startswith(f"village.{RECORD}.cz="):
            out.append(f"village.{RECORD}.cz=599.0"); fixed += 1
        else:
            out.append(line)
    PROPS.write_text("\n".join(out) + "\n", encoding="utf-8")
    log(f"fix done: {fixed} line(s) restored for record {RECORD} (name -> Village 3, center -> 573,599)")


if __name__ == "__main__":
    main()
